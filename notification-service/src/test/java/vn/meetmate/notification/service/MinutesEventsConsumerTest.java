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
import vn.meetmate.notification.client.TeamMembers;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.exception.BusinessException;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.MinutesEventsListener;
import vn.meetmate.notification.realtime.MeetingStateMessage;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** MINH-22 (UC-SUM-01, UC-SUM-05) với message mẫu docs/kafka/samples. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:minutesevents;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MinutesEventsConsumerTest {
    static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    static final String STATE = "/topic/meetings/" + MEETING + "/state";
    static final UUID TEAM = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa");
    static final String LAN = "11111111-1111-4111-8111-111111111111";
    static final String MINH = "22222222-2222-4222-8222-222222222222";
    static final String HA = "33333333-3333-4333-8333-333333333333";

    @Autowired MinutesEventsListener listener;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoSpyBean SimpMessagingTemplate messaging;
    @MockitoBean TeamMembers members;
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
        reset(members);
        db.update("INSERT INTO user_directory (user_id, email, display_name, synced_at) VALUES (?, ?, 'Lan', ?)",
                LAN, "lan@example.com", Timestamp.from(Instant.now()));
    }

    @Test
    void progressPushesProcessingStatusOnceWithoutNotification() throws Exception {
        String progressed = NotificationTestSupport.sample("processing.progressed");
        consume("processing.progressed", progressed);
        consume("processing.progressed", progressed);

        MeetingStateMessage state = singleState();
        assertThat(state.kind()).isEqualTo("PROCESSING_CHANGED");
        assertThat(state.processingStatus()).isEqualTo("SUMMARIZING");
        assertThat(state.status()).isNull();
        assertThat(state.occurredAt()).isEqualTo(Instant.parse("2026-12-15T04:01:30Z"));
        assertThat(count("notifications")).isZero();
    }

    @Test
    void draftReadyGoesToHostInAppOnly() throws Exception {
        consume("summary.generated", NotificationTestSupport.sample("summary.generated"));
        consume("summary.generated", event("summary.generated", node -> node.put("generation", 2)));

        List<Map<String, Object>> rows = db.queryForList(
                "SELECT user_id, type, title, body, link, meeting_id, team_id FROM notifications ORDER BY title");
        assertThat(rows).hasSize(2).allSatisfy(row -> {
            assertThat(row).containsEntry("USER_ID", LAN).containsEntry("TYPE", "MINUTES_DRAFT_READY")
                    .containsEntry("LINK", "meetmate://meetings/" + MEETING + "/minutes")
                    .containsEntry("MEETING_ID", MEETING).containsEntry("TEAM_ID", null);
            // BR-NOTI-03: không chép nội dung biên bản vào thông báo.
            assertThat((String) row.get("BODY")).doesNotContain("Nhóm demo");
        });
        assertThat(rows).extracting(row -> row.get("TITLE"))
                .containsExactly("Biên bản nháp đã sẵn sàng", "Bản tóm tắt mới đã sẵn sàng");
        assertThat(count("email_deliveries")).isZero();
        verify(messaging, never()).convertAndSend(eq(STATE), any(Object.class));
    }

    @Test
    void hostWhoEnabledEmailGetsNoticeEmail() throws Exception {
        db.update("INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled,"
                + " updated_at) VALUES (?, 'MINUTES_DRAFT_READY', TRUE, TRUE, ?)", LAN, Timestamp.from(Instant.now()));

        consume("summary.generated", NotificationTestSupport.sample("summary.generated"));

        var email = db.queryForMap("SELECT * FROM email_deliveries");
        assertThat(email).containsEntry("TEMPLATE_KEY", "notification-notice").containsEntry("TO_EMAIL",
                "lan@example.com");
        assertThat(json.readValue((String) email.get("TEMPLATE_DATA"), Map.class))
                .containsEntry("heading", "Biên bản nháp đã sẵn sàng");
    }

    @Test
    void failurePushesFailedAndTellsHostWhatToDo() throws Exception {
        consume("processing.failed", NotificationTestSupport.sample("processing.failed"));

        MeetingStateMessage state = singleState();
        assertThat(state.kind()).isEqualTo("PROCESSING_CHANGED");
        assertThat(state.processingStatus()).isEqualTo("FAILED");
        var row = db.queryForMap("SELECT user_id, type, title, body, link FROM notifications");
        assertThat(row).containsEntry("USER_ID", LAN).containsEntry("TYPE", "PROCESSING_FAILED")
                .containsEntry("TITLE", "Chưa tạo được tóm tắt")
                .containsEntry("BODY", "Dịch vụ AI đang lỗi nên MeetMate chưa tạo được tóm tắt cuộc họp. Bấm \"Tạo lại\""
                        + " ở chi tiết cuộc họp để thử lại.")
                .containsEntry("LINK", "meetmate://meetings/" + MEETING);

        consume("processing.failed", event("processing.failed", node -> node.put("reason", "INSUFFICIENT_CONTENT")
                .put("retryable", false)));
        assertThat(db.queryForList("SELECT body FROM notifications WHERE title = ?", String.class,
                "Không đủ nội dung để tạo tóm tắt")).singleElement().asString().doesNotContain("Tạo lại");

        assertThatThrownBy(() -> consume("processing.failed",
                event("processing.failed", node -> node.put("reason", "UNKNOWN"))))
                .isInstanceOf(InvalidEventException.class);
    }

    @Test
    void publishedNotifiesAndEmailsEveryMemberExceptPublisher() throws Exception {
        when(members.list(TEAM)).thenReturn(List.of(member(LAN, "OWNER", "lan@example.com"),
                member(MINH, "MEMBER", "Minh@Example.com"), member(HA, "MEMBER", "ha@example.com")));
        db.update("INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled,"
                + " updated_at) VALUES (?, 'MINUTES_PUBLISHED', FALSE, TRUE, ?)", HA, Timestamp.from(Instant.now()));
        String published = NotificationTestSupport.sample("minutes.published");

        consume("minutes.published", published);
        consume("minutes.published", published);

        List<Map<String, Object>> rows = db.queryForList(
                "SELECT user_id, title, body, link, team_id FROM notifications ORDER BY user_id");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(MINH, HA);
        assertThat(rows.getFirst()).containsEntry("TITLE", "Biên bản đã phát hành: Họp sprint 3")
                .containsEntry("BODY", "Biên bản cuộc họp \"Họp sprint 3\" của nhóm Nhóm đồ án MeetMate lúc 09:58 ngày"
                        + " 15/12/2026 đã được phát hành.")
                .containsEntry("LINK", "meetmate://meetings/" + MEETING + "/minutes")
                .containsEntry("TEAM_ID", TEAM.toString());
        // Hà tắt email loại này; email Minh lấy từ team-service, không hỏi auth-service.
        var email = db.queryForMap("SELECT * FROM email_deliveries");
        assertThat(email).containsEntry("USER_ID", MINH).containsEntry("TO_EMAIL", "minh@example.com")
                .containsEntry("TEMPLATE_KEY", "minutes-published");
        Map<String, Object> data = json.readValue((String) email.get("TEMPLATE_DATA"), Map.class);
        assertThat(data).containsEntry("overview", "Nhóm demo phần phiên âm trực tiếp và phân việc cho sprint 4.")
                .containsEntry("decisions", List.of("Demo với giảng viên vào thứ Sáu ngày 18/12",
                        "Minh phụ trách màn hình biên bản"))
                .containsEntry("aiGenerated", false).containsEntry("republished", false)
                .containsEntry("startAt", "09:58 ngày 15/12/2026");
        verify(members, times(1)).list(TEAM);
    }

    @Test
    void republishSaysUpdatedAndTeamServiceOutageIsRetried() throws Exception {
        when(members.list(TEAM)).thenReturn(List.of(member(MINH, "MEMBER", "minh@example.com")));
        consume("minutes.published", event("minutes.published", node -> node.put("republished", true)));
        assertThat(db.queryForObject("SELECT title FROM notifications", String.class))
                .isEqualTo("Biên bản đã được cập nhật: Họp sprint 3");

        when(members.list(TEAM)).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "down"));
        String retried = event("minutes.published", node -> { });
        assertThatThrownBy(() -> consume("minutes.published", retried)).isInstanceOf(BusinessException.class);
        // Transaction rollback nên lần retry sau vẫn xử lý được message này.
        assertThat(db.queryForObject("SELECT COUNT(*) FROM processed_events WHERE id = ?", Integer.class,
                json.readTree(retried).get("messageId").asText())).isZero();

        assertThatThrownBy(() -> consume("minutes.published",
                event("minutes.published", node -> node.put("timezone", "Mars/Base"))))
                .isInstanceOf(InvalidEventException.class);
    }

    private static TeamMembers.Member member(String userId, String role, String email) {
        return new TeamMembers.Member(UUID.fromString(userId), role, "Người", email);
    }

    private void consume(String topic, String body) {
        listener.onMessage(new ConsumerRecord<>(topic, 0, 0, MEETING, body));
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

    private MeetingStateMessage singleState() {
        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(messaging, times(1)).convertAndSend(eq(STATE), payload.capture());
        return (MeetingStateMessage) payload.getValue();
    }
}
