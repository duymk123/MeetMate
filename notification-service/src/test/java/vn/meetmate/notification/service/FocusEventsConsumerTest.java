package vn.meetmate.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.messaging.FocusEventsListener;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.MeetingEventsListener;
import vn.meetmate.notification.realtime.FocusLiveSequences;
import vn.meetmate.notification.realtime.FocusLiveStatusMessage;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** MINH-26 (UC-FOCUS-04, 05, 07, 08) với message mẫu docs/kafka/samples. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:focusevents;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FocusEventsConsumerTest {
    static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    static final UUID MEETING_ID = UUID.fromString(MEETING);
    static final String FOCUS = "/topic/meetings/" + MEETING + "/focus";
    static final String WARNING = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";
    static final String TEAM = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    static final String LAN = "11111111-1111-4111-8111-111111111111";
    static final String HA = "33333333-3333-4333-8333-333333333333";

    @Autowired FocusEventsListener listener;
    @Autowired MeetingEventsListener meetings;
    @Autowired FocusLiveSequences sequences;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoSpyBean SimpMessagingTemplate messaging;
    @MockitoBean UserProfiles profiles;
    @MockitoBean JavaMailSender mail;

    @BeforeAll
    void schema() throws IOException {
        NotificationTestSupport.createSchema(db);
    }

    @BeforeEach
    void clean() {
        NotificationTestSupport.clear(db);
        clearInvocations(messaging);
        sequences.forget(MEETING_ID);
    }

    @Test
    void liveStatusPushesOnlyCountsAndDropsStaleSequences() throws Exception {
        String live = NotificationTestSupport.sample("focus.live-status");
        consume("focus.live-status", MEETING, live);
        consume("focus.live-status", MEETING, live);
        consume("focus.live-status", MEETING, event("focus.live-status", node -> node.put("sequence", 6)
                .put("distractedCount", 3)));
        consume("focus.live-status", MEETING, event("focus.live-status", node -> node.put("sequence", 8)
                .put("distractedCount", 0)));

        List<FocusLiveStatusMessage> pushed = pushed(2);
        assertThat(pushed.getFirst()).isEqualTo(new FocusLiveStatusMessage(MEETING_ID, 1, 3,
                Instant.parse("2026-12-15T03:35:00Z")));
        assertThat(pushed.getLast().distractedCount()).isZero();
        // BR-FOCUS-03: payload chỉ có số, không có hostId, userId hay sequence.
        assertThat(json.readTree(json.writeValueAsString(pushed.getFirst())).fieldNames())
                .toIterable().containsExactlyInAnyOrder("meetingId", "distractedCount", "monitoredCount", "updatedAt");
        assertThat(count("notifications")).isZero();
    }

    @Test
    void meetingEndResetsTheSequence() throws Exception {
        consume("focus.live-status", MEETING, NotificationTestSupport.sample("focus.live-status"));
        meetings.onMessage(new ConsumerRecord<>("meeting.ended", 0, 0, MEETING,
                NotificationTestSupport.sample("meeting.ended")));
        consume("focus.live-status", MEETING, event("focus.live-status", node -> node.put("sequence", 1)));

        assertThat(pushed(2)).hasSize(2);
    }

    @Test
    void reportReadyTellsHostAndEachParticipantWithVietnamDeadline() throws Exception {
        String report = NotificationTestSupport.sample("focus.report-ready");
        consume("focus.report-ready", MEETING, report);
        consume("focus.report-ready", MEETING, report);

        List<Map<String, Object>> rows = db.queryForList(
                "SELECT user_id, type, title, body, link, team_id, meeting_id FROM notifications ORDER BY user_id");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(LAN, HA);
        assertThat(rows).allSatisfy(row -> assertThat(row).containsEntry("TYPE", "FOCUS_REPORT_READY")
                .containsEntry("TEAM_ID", TEAM).containsEntry("MEETING_ID", MEETING));
        assertThat(rows.get(0)).containsEntry("TITLE", "Báo cáo tập trung đã sẵn sàng")
                .containsEntry("BODY", "Báo cáo tập trung của cuộc họp \"Họp sprint 3\" đã sẵn sàng.")
                .containsEntry("LINK", "meetmate://meetings/" + MEETING + "/focus-report");
        assertThat(rows.get(1)).containsEntry("TITLE", "Bạn có 2 cảnh báo tập trung")
                .containsEntry("BODY", "Bạn có 2 cảnh báo trong cuộc họp \"Họp sprint 3\", giải trình trước 11:00 ngày"
                        + " 22/12/2026 (giờ Việt Nam).")
                .containsEntry("LINK", "meetmate://focus/me");
        assertThat(count("email_deliveries")).isZero();
    }

    @Test
    void hostWithWarningsGetsOneCombinedNotification() throws Exception {
        consume("focus.report-ready", MEETING, event("focus.report-ready", node -> node.putArray(
                "participantsWithWarnings").addObject().put("userId", LAN).put("warningCount", 1)));

        assertThat(db.queryForList("SELECT body FROM notifications", String.class)).containsExactly(
                "Báo cáo tập trung của cuộc họp \"Họp sprint 3\" đã sẵn sàng. Bạn có 1 cảnh báo, giải trình trước"
                        + " 11:00 ngày 22/12/2026 (giờ Việt Nam).");
    }

    @Test
    void disputeGoesToHostAndDecisionGoesBackToParticipant() throws Exception {
        consume("focus.warning-disputed", WARNING, NotificationTestSupport.sample("focus.warning-disputed"));
        consume("focus.dispute-resolved", WARNING, NotificationTestSupport.sample("focus.dispute-resolved"));
        consume("focus.dispute-resolved", WARNING, event("focus.dispute-resolved",
                node -> node.put("decision", "UPHELD")));

        var disputed = db.queryForMap("SELECT user_id, title, body, link FROM notifications WHERE type = ?",
                "FOCUS_DISPUTE_SUBMITTED");
        assertThat(disputed).containsEntry("USER_ID", LAN).containsEntry("TITLE", "Có giải trình mới cần xử lý")
                .containsEntry("BODY", "Hà đã giải trình một cảnh báo trong cuộc họp \"Họp sprint 3\". Hạn xử lý 11:00"
                        + " ngày 29/12/2026 (giờ Việt Nam).")
                .containsEntry("LINK", "meetmate://meetings/" + MEETING + "/focus-report");
        List<Map<String, Object>> resolved = db.queryForList(
                "SELECT user_id, body, link FROM notifications WHERE type = 'FOCUS_DISPUTE_RESOLVED' ORDER BY body");
        assertThat(resolved).allSatisfy(row -> assertThat(row).containsEntry("USER_ID", HA)
                .containsEntry("LINK", "meetmate://focus/me"));
        assertThat(resolved).extracting(row -> (String) row.get("BODY")).containsExactly(
                "Chủ trì giữ nguyên cảnh báo của bạn trong cuộc họp \"Họp sprint 3\".",
                "Chủ trì đã chấp nhận giải trình của bạn trong cuộc họp \"Họp sprint 3\". Cảnh báo được gỡ khỏi báo cáo.");

        assertThatThrownBy(() -> consume("focus.dispute-resolved", WARNING, event("focus.dispute-resolved",
                node -> node.put("decision", "EXPIRED")))).isInstanceOf(InvalidEventException.class);
    }

    private void consume(String topic, String key, String body) {
        listener.onMessage(new ConsumerRecord<>(topic, 0, 0, key, body));
    }

    private String event(String topic, Consumer<ObjectNode> change) throws IOException {
        ObjectNode node = (ObjectNode) json.readTree(NotificationTestSupport.sample(topic));
        node.put("messageId", UUID.randomUUID().toString());
        change.accept(node);
        return json.writeValueAsString(node);
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private List<FocusLiveStatusMessage> pushed(int expected) {
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messaging, times(expected)).convertAndSend(eq(FOCUS), payload.capture());
        return payload.getAllValues().stream().map(FocusLiveStatusMessage.class::cast).toList();
    }
}
