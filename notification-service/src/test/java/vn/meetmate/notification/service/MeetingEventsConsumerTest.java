package vn.meetmate.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.MeetingEventsListener;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** MINH-17 (UC-MEET-01, UC-MEET-02) với message mẫu docs/kafka/samples/meeting.*.json. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:meetingevents;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MeetingEventsConsumerTest {
    static final Instant NOW = Instant.parse("2026-12-13T04:00:05Z");
    static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    static final String LAN = "11111111-1111-4111-8111-111111111111";
    static final String MINH = "22222222-2222-4222-8222-222222222222";
    static final String HA = "33333333-3333-4333-8333-333333333333";
    static final String TU = "44444444-4444-4444-8444-444444444444";

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        NotificationTestSupport.MutableClock testClock() {
            return new NotificationTestSupport.MutableClock(NOW);
        }
    }

    @Autowired MeetingEventsListener listener;
    @Autowired MeetingReminderScheduler scheduler;
    @Autowired NotificationTestSupport.MutableClock clock;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoBean UserProfiles profiles;
    @MockitoBean JavaMailSender mail;

    @BeforeAll
    void schema() throws IOException {
        NotificationTestSupport.createSchema(db);
    }

    @BeforeEach
    void clean() {
        NotificationTestSupport.clear(db);
        clock.set(NOW);
        for (String[] user : new String[][]{{LAN, "lan@example.com"}, {MINH, "minh@example.com"},
                {HA, "ha@example.com"}, {TU, "tu@example.com"}}) {
            db.update("INSERT INTO user_directory (user_id, email, display_name, synced_at) VALUES (?, ?, 'Người', ?)",
                    user[0], user[1], Timestamp.from(NOW));
        }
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

    private static void ids(ObjectNode node, String field, String... ids) {
        ArrayNode array = node.putArray(field);
        for (String id : ids) array.add(id);
    }

    private List<Map<String, Object>> notifications(String type) {
        return db.queryForList("SELECT * FROM notifications WHERE type = ? ORDER BY user_id", type);
    }

    private List<String> emailsTo(String type) {
        return db.queryForList("SELECT to_email FROM email_deliveries WHERE type = ? ORDER BY to_email", String.class, type);
    }

    private Map<String, Object> reminder() {
        return db.queryForMap("SELECT * FROM meeting_reminders WHERE meeting_id = ?", MEETING);
    }

    @Test
    void scheduledNotifiesInviteesExceptHostAndPlansReminder() throws Exception {
        String sample = NotificationTestSupport.sample("meeting.scheduled");
        consume("meeting.scheduled", sample);
        consume("meeting.scheduled", sample);

        var rows = notifications("MEETING_SCHEDULED");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(MINH, HA);
        assertThat(rows.get(0)).containsEntry("MEETING_ID", MEETING)
                .containsEntry("TEAM_ID", "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")
                .containsEntry("LINK", "meetmate://meetings/" + MEETING)
                .containsEntry("TITLE", "Lời mời họp: Họp sprint 3");
        // 02:00Z là 09:00 giờ Việt Nam: giờ theo múi giờ của cuộc họp.
        assertThat((String) rows.get(0).get("BODY")).isEqualTo(
                "Lan mời bạn họp \"Họp sprint 3\" của nhóm Nhóm đồ án MeetMate lúc 09:00 ngày 15/12/2026.");
        assertThat(emailsTo("MEETING_SCHEDULED")).containsExactly("ha@example.com", "minh@example.com");
        var data = json.readValue((String) db.queryForList("SELECT template_data FROM email_deliveries", String.class)
                .get(0), Map.class);
        assertThat(data).containsEntry("startAt", "09:00 ngày 15/12/2026").containsEntry("hostName", "Lan")
                .containsEntry("externalMeetingUrl", "https://meet.google.com/abc-defg-hij");
        assertThat(reminder()).containsEntry("STATUS", "PENDING").containsEntry("MEETING_VERSION", 1L)
                .containsEntry("REMIND_AT", Timestamp.from(Instant.parse("2026-12-15T01:45:00Z")));
    }

    @Test
    void emailFollowsPreferenceButInAppStays() throws Exception {
        db.update("INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled, updated_at) VALUES (?, 'MEETING_SCHEDULED', FALSE, TRUE, ?)",
                HA, Timestamp.from(NOW));
        consume("meeting.scheduled", NotificationTestSupport.sample("meeting.scheduled"));

        assertThat(notifications("MEETING_SCHEDULED")).hasSize(2);
        assertThat(emailsTo("MEETING_SCHEDULED")).containsExactly("minh@example.com");
    }

    @Test
    void startImmediatelyHasNoReminder() throws Exception {
        consume("meeting.scheduled", event("meeting.scheduled", node -> node.put("startImmediately", true)));

        assertThat(notifications("MEETING_SCHEDULED")).hasSize(2);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM meeting_reminders", Integer.class)).isZero();
    }

    @Test
    void timeChangeNotifiesOthersWithEmailAndMovesReminder() throws Exception {
        consume("meeting.scheduled", NotificationTestSupport.sample("meeting.scheduled"));
        db.update("UPDATE meeting_reminders SET status = 'SENT', sent_at = ?", Timestamp.from(NOW));

        consume("meeting.updated", NotificationTestSupport.sample("meeting.updated"));

        var rows = notifications("MEETING_UPDATED");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(MINH, HA);
        assertThat((String) rows.get(0).get("BODY")).isEqualTo("Cuộc họp \"Họp sprint 3\" của nhóm Nhóm đồ án MeetMate"
                + " dời sang 10:00 ngày 15/12/2026. Điều khoản ghi âm đã đổi, bạn cần đồng ý lại trước khi vào phòng.");
        assertThat(emailsTo("MEETING_UPDATED")).containsExactly("ha@example.com", "minh@example.com");
        assertThat(reminder()).containsEntry("STATUS", "PENDING").containsEntry("MEETING_VERSION", 2L)
                .containsEntry("SENT_AT", null)
                .containsEntry("REMIND_AT", Timestamp.from(Instant.parse("2026-12-15T02:45:00Z")));
    }

    @Test
    void otherChangesNotifyWithoutEmail() throws Exception {
        consume("meeting.updated", event("meeting.updated", node -> {
            ids(node, "changedFields", "title");
            node.remove("previousScheduledStartAt");
            node.put("termsChanged", false);
        }));

        assertThat(notifications("MEETING_UPDATED")).extracting(row -> row.get("BODY")).containsOnly(
                "Chủ trì đã cập nhật cuộc họp \"Họp sprint 3\" của nhóm Nhóm đồ án MeetMate.");
        assertThat(emailsTo("MEETING_UPDATED")).isEmpty();
    }

    @Test
    void addedAndRemovedInviteesGetTheirOwnNotifications() throws Exception {
        consume("meeting.updated", event("meeting.updated", node -> {
            ids(node, "changedFields", "inviteeIds");
            node.remove("previousScheduledStartAt");
            node.put("termsChanged", false);
            ids(node, "inviteeIds", LAN, MINH, TU);
            ids(node, "addedInviteeIds", TU);
            ids(node, "removedInviteeIds", HA);
            node.putNull("updatedBy");
        }));

        assertThat(notifications("MEETING_SCHEDULED")).extracting(row -> row.get("USER_ID")).containsExactly(TU);
        assertThat(notifications("MEETING_SCHEDULED").get(0).get("BODY")).isEqualTo(
                "Bạn được mời họp \"Họp sprint 3\" của nhóm Nhóm đồ án MeetMate lúc 10:00 ngày 15/12/2026.");
        assertThat(notifications("MEETING_CANCELLED")).extracting(row -> row.get("USER_ID")).containsExactly(HA);
        // Chỉ đổi danh sách mời: người còn lại không bị báo.
        assertThat(notifications("MEETING_UPDATED")).isEmpty();
        assertThat(emailsTo("MEETING_SCHEDULED")).containsExactly("tu@example.com");
        assertThat(emailsTo("MEETING_CANCELLED")).containsExactly("ha@example.com");
        assertThat(json.readValue((String) reminder().get("RECIPIENT_IDS"), List.class)).containsExactly(LAN, MINH, TU);
    }

    @Test
    void olderVersionDoesNotOverwriteReminder() throws Exception {
        consume("meeting.updated", NotificationTestSupport.sample("meeting.updated"));
        consume("meeting.scheduled", NotificationTestSupport.sample("meeting.scheduled"));

        assertThat(reminder()).containsEntry("MEETING_VERSION", 2L)
                .containsEntry("SCHEDULED_START_AT", Timestamp.from(Instant.parse("2026-12-15T03:00:00Z")));
    }

    @Test
    void cancelledNotifiesEveryoneButCancellerAndCancelsReminder() throws Exception {
        consume("meeting.scheduled", NotificationTestSupport.sample("meeting.scheduled"));
        consume("meeting.cancelled", NotificationTestSupport.sample("meeting.cancelled"));

        var rows = notifications("MEETING_CANCELLED");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(MINH);
        assertThat((String) rows.get(0).get("BODY")).isEqualTo("Cuộc họp \"Họp sprint 3\" của nhóm Nhóm đồ án MeetMate"
                + " lúc 10:00 ngày 15/12/2026 đã bị hủy. Lý do: Dời sang tuần sau");
        assertThat(emailsTo("MEETING_CANCELLED")).containsExactly("minh@example.com");
        assertThat(reminder()).containsEntry("STATUS", "CANCELLED").containsEntry("MEETING_VERSION", 3L);
    }

    @Test
    void startedEarlyCancelsPendingReminder() throws Exception {
        consume("meeting.scheduled", NotificationTestSupport.sample("meeting.scheduled"));
        consume("meeting.started", NotificationTestSupport.sample("meeting.started"));

        assertThat(reminder()).containsEntry("STATUS", "CANCELLED");
        clock.set(Instant.parse("2026-12-15T01:50:00Z"));
        scheduler.sendDue();
        assertThat(notifications("MEETING_REMINDER")).isEmpty();
    }

    @Test
    void schedulerRemindsEveryInviteeOnceInAppOnly() throws Exception {
        consume("meeting.scheduled", NotificationTestSupport.sample("meeting.scheduled"));
        clock.set(Instant.parse("2026-12-15T01:44:59Z"));
        scheduler.sendDue();
        assertThat(notifications("MEETING_REMINDER")).isEmpty();

        clock.set(Instant.parse("2026-12-15T01:45:00Z"));
        scheduler.sendDue();
        scheduler.sendDue();

        var rows = notifications("MEETING_REMINDER");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(LAN, MINH, HA);
        assertThat(rows.get(0)).containsEntry("TITLE", "Sắp đến giờ họp: Họp sprint 3")
                .containsEntry("BODY", "Cuộc họp \"Họp sprint 3\" bắt đầu lúc 09:00.")
                .containsEntry("MEETING_ID", MEETING);
        assertThat(emailsTo("MEETING_REMINDER")).isEmpty();
        assertThat(reminder()).containsEntry("STATUS", "SENT");
    }

    @Test
    void reminderPastMeetingTimeIsSkipped() throws Exception {
        consume("meeting.scheduled", NotificationTestSupport.sample("meeting.scheduled"));
        clock.set(Instant.parse("2026-12-15T02:00:00Z"));
        scheduler.sendDue();

        assertThat(notifications("MEETING_REMINDER")).isEmpty();
        assertThat(reminder()).containsEntry("STATUS", "SKIPPED");
    }

    @Test
    void invalidContractGoesToDlqWithoutClaim() throws Exception {
        assertThatThrownBy(() -> consume("meeting.scheduled",
                event("meeting.scheduled", node -> node.put("timezone", "Sao/Hoa"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("meeting.updated",
                event("meeting.updated", node -> node.remove("changedFields"))))
                .isInstanceOf(InvalidEventException.class);
        assertThat(db.queryForObject("SELECT COUNT(*) FROM processed_events", Integer.class)).isZero();
    }
}
