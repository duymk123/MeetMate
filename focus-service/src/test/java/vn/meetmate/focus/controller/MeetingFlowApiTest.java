package vn.meetmate.focus.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.focus.client.MeetingClient;
import vn.meetmate.focus.client.MeetingClient.Participant;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.common.BusinessRole;
import vn.meetmate.focus.messaging.KafkaTopics;
import vn.meetmate.focus.messaging.MeetingEventsListener;
import vn.meetmate.focus.messaging.OutboxPublisher;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.mockito.Mockito.doReturn;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phần chung của test theo luồng cuộc họp: message mẫu của docs/kafka/samples qua listener thật, API qua HTTP, schema
 * thật trên H2. meeting-service giả bằng MeetingClient. Đồng hồ đứng yên để kiểm đúng từng giây.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:focusmeeting;MODE=MySQL;DB_CLOSE_DELAY=-1;TIME ZONE=UTC",
        "spring.datasource.username=sa", "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false", "meetmate.kafka.listener-auto-startup=false"})
@AutoConfigureMockMvc
@Import(MeetingFlowApiTest.FixedClock.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class MeetingFlowApiTest {
    static final String SESSIONS = "/api/v1/focus/sessions";
    static final UUID MEETING = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb");
    static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final UUID HA = UUID.fromString("33333333-3333-4333-8333-333333333333");
    /** startedAt của message mẫu. Các mốc trong test tính bằng giây từ đây. */
    static final Instant STARTED = Instant.parse("2026-12-15T02:58:00Z");
    static final Consumer<ObjectNode> UNCHANGED = body -> {
    };

    static final class TestClock extends Clock {
        private volatile Instant now = STARTED;

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired TestClock clock;
    @Autowired MeetingEventsListener listener;
    @Autowired KafkaListenerEndpointRegistry listeners;
    @MockitoBean MeetingClient meetings;
    @MockitoBean OutboxPublisher publisher;

    @BeforeAll
    void schema() throws Exception {
        FocusTestSchema.create(db);
    }

    @BeforeEach
    void everyoneJoinedALiveMeeting() {
        for (String table : List.of("outbox_events", "processed_events", "warning_disputes", "focus_warnings",
                "focus_self_pauses", "focus_sessions", "focus_participant_reports", "focus_reports",
                "meeting_focus_policies")) {
            db.update("DELETE FROM " + table);
        }
        setTime(0);
        participant(LAN, "Lan", "JOINED", "LIVE", true);
        participant(MINH, "Minh", "JOINED", "LIVE", true);
        participant(HA, "Hà", "JOINED", "LIVE", true);
    }

    // ---- Message ----

    void started(Consumer<ObjectNode> change) throws Exception {
        event(KafkaTopics.MEETING_STARTED, change);
    }

    void left(Consumer<ObjectNode> change) throws Exception {
        event(KafkaTopics.PARTICIPANT_LEFT, change);
    }

    void event(String topic, Consumer<ObjectNode> change) throws Exception {
        ObjectNode body = (ObjectNode) json.readTree(
                Files.readString(Path.of("..", "docs", "kafka", "samples", topic + ".json")));
        change.accept(body);
        listener.onMessage(new ConsumerRecord<>(topic, 0, 0, MEETING.toString(), body.toString()));
    }

    static ObjectNode focus(ObjectNode body) {
        return (ObjectNode) body.get("focusPolicy");
    }

    // ---- Request ----

    void participant(UUID userId, String name, String status, String meetingStatus, boolean consent) {
        doReturn(new Participant(userId, name, status, meetingStatus, consent))
                .when(meetings).getParticipant(MEETING, userId);
    }

    static RequestPostProcessor user(UUID id) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(id, BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }

    ObjectNode openBody() {
        ObjectNode body = json.createObjectNode().put("meetingId", MEETING.toString())
                .put("clientStartedAt", time(-3600).toString()).put("appVersion", "0.1.0");
        body.putArray("unavailableSignals").add("S3_NOT_LOOKING").add("S2_ABSENT").add("S2_ABSENT");
        return body;
    }

    MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Object body) throws Exception {
        return request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
    }

    MockHttpServletRequestBuilder openRequest(UUID actor) throws Exception {
        return body(post(SESSIONS), openBody()).with(user(actor));
    }

    ResultActions open(UUID actor) throws Exception {
        return mvc.perform(openRequest(actor));
    }

    MockHttpServletRequestBuilder actRequest(String session, UUID actor, String action, long second)
            throws Exception {
        return body(post(SESSIONS + "/" + session + "/" + action), Map.of("at", time(second).toString()))
                .with(user(actor));
    }

    ResultActions act(String session, UUID actor, String action, long second) throws Exception {
        return mvc.perform(actRequest(session, actor, action, second));
    }

    MockHttpServletRequestBuilder signals(String session, UUID actor, List<String> signals) throws Exception {
        return body(patch(SESSIONS + "/" + session), Map.of("unavailableSignals", signals)).with(user(actor));
    }

    ResultActions expectError(MockHttpServletRequestBuilder request, int status, String code) throws Exception {
        return mvc.perform(request).andExpect(status().is(status)).andExpect(jsonPath("$.code").value(code));
    }

    /** Cảnh báo S1 YouTube bắt đầu ở giây from; to null khi tín hiệu chưa hết. */
    ObjectNode youtube(long from, Integer to) {
        return warningBody("S1_OFF_MEETING_APP", from, to).put("appCategory", "VIDEO").put("catalogItemKey", "youtube");
    }

    ObjectNode idle(long from, Integer to) {
        return warningBody("S4_IDLE_SILENT", from, to);
    }

    private ObjectNode warningBody(String signal, long from, Integer to) {
        ObjectNode body = json.createObjectNode().put("clientEventId", UUID.randomUUID().toString())
                .put("signal", signal).put("startedAt", time(from).toString()).put("confidence", 0.95);
        return to == null ? body : body.put("endedAt", time(to).toString());
    }

    MockHttpServletRequestBuilder raiseRequest(String session, UUID actor, ObjectNode warning) throws Exception {
        return body(post(SESSIONS + "/" + session + "/warnings"), warning).with(user(actor));
    }

    /** Gửi một cảnh báo mới, trả warningId. */
    String raise(String session, UUID actor, ObjectNode warning) throws Exception {
        return json.readTree(mvc.perform(raiseRequest(session, actor, warning)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsByteArray()).get("warningId").asText();
    }

    MockHttpServletRequestBuilder endRequest(String warning, UUID actor, long second) throws Exception {
        return body(patch("/api/v1/focus/warnings/" + warning), Map.of("endedAt", time(second).toString()))
                .with(user(actor));
    }

    String sessionId(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsByteArray())
                .get("session").get("sessionId").asText();
    }

    // ---- Dữ liệu ----

    void setTime(long second) {
        clock.now = time(second);
    }

    static Instant time(long second) {
        return STARTED.plusSeconds(second);
    }

    static LocalDateTime local(long second) {
        return LocalDateTime.ofInstant(time(second), ZoneOffset.UTC);
    }

    Map<String, Object> session(UUID userId) {
        return db.queryForMap("SELECT * FROM focus_sessions WHERE user_id = ?", userId.toString());
    }

    int count(String sql) {
        return db.queryForObject(sql, Integer.class);
    }

    List<JsonNode> liveStatus() throws Exception {
        List<JsonNode> events = events(KafkaTopics.FOCUS_LIVE_STATUS);
        events.sort(Comparator.comparing(event -> event.get("sequence").asInt()));
        return events;
    }

    List<JsonNode> events(String topic) throws Exception {
        List<JsonNode> events = new ArrayList<>();
        for (String payload : db.queryForList("SELECT CAST(payload AS VARCHAR) FROM outbox_events "
                + "WHERE event_type = ?", String.class, topic)) {
            events.add(unwrap(payload));
        }
        return events;
    }

    /** Cột JSON của H2 có thể trả chuỗi JSON bọc thêm một lớp nháy. */
    JsonNode unwrap(String value) throws Exception {
        JsonNode node = json.readTree(value);
        return node.isTextual() ? json.readTree(node.asText()) : node;
    }
}
