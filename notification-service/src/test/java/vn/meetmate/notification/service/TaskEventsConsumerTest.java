package vn.meetmate.notification.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.TaskEventsListener;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** MINH-23 (UC-TASK-01, 02, 04, 05, UC-TEAM-04 bước 6) với message mẫu docs/kafka/samples. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:taskevents;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TaskEventsConsumerTest {
    static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
    static final String TEAM = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    static final String TASK = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
    static final String LAN = "11111111-1111-4111-8111-111111111111";
    static final String MINH = "22222222-2222-4222-8222-222222222222";
    static final String HA = "33333333-3333-4333-8333-333333333333";

    @Autowired TaskEventsListener listener;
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
        for (String[] user : new String[][]{{LAN, "lan@example.com", "Lan"}, {MINH, "minh@example.com", "Minh"},
                {HA, "ha@example.com", "Hà"}}) {
            db.update("INSERT INTO user_directory (user_id, email, display_name, synced_at) VALUES (?, ?, ?, ?)",
                    user[0], user[1], user[2], Timestamp.from(Instant.now()));
        }
    }

    @Test
    void suggestionsGoToHostAndEmptyRunsAreSilent() throws Exception {
        String suggested = NotificationTestSupport.sample("tasks.suggested");
        consume("tasks.suggested", MEETING, suggested);
        consume("tasks.suggested", MEETING, suggested);
        consume("tasks.suggested", MEETING, event("tasks.suggested", node -> node.put("suggestedCount", 0)));

        var row = db.queryForMap("SELECT user_id, type, title, body, link, team_id, meeting_id FROM notifications");
        assertThat(row).containsEntry("USER_ID", LAN).containsEntry("TYPE", "TASKS_SUGGESTED")
                .containsEntry("TITLE", "Có 4 việc gợi ý chờ duyệt")
                .containsEntry("BODY", "Cuộc họp \"Họp sprint 3\" có 4 việc AI gợi ý đang chờ bạn duyệt.")
                .containsEntry("LINK", "meetmate://meetings/" + MEETING + "/task-suggestions")
                .containsEntry("TEAM_ID", TEAM).containsEntry("MEETING_ID", MEETING);
        assertThat(count("email_deliveries")).isZero();
        assertThat(count("processed_events")).isEqualTo(2);
    }

    @Test
    void ownerHearsWhichTasksLostTheirAssignee() throws Exception {
        consume("tasks.unassigned", TEAM, NotificationTestSupport.sample("tasks.unassigned"));
        consume("tasks.unassigned", TEAM, event("tasks.unassigned", node -> node.putArray("tasks")));

        var row = db.queryForMap("SELECT user_id, type, title, body, link FROM notifications");
        assertThat(row).containsEntry("USER_ID", LAN).containsEntry("TYPE", "TEAM_MEMBER_REMOVED")
                .containsEntry("TITLE", "1 việc vừa mất người phụ trách")
                .containsEntry("BODY", "Hà đã rời nhóm. Các việc không còn người phụ trách: \"Viết đặc tả Kafka\".")
                .containsEntry("LINK", "meetmate://teams");
        // Trưởng nhóm chỉ nhận trong app.
        assertThat(count("email_deliveries")).isZero();
    }

    @Test
    void newAssigneeGetsNotificationAndEmailWithVietnamTime() throws Exception {
        String assigned = NotificationTestSupport.sample("task.assigned");
        consume("task.assigned", TASK, assigned);
        consume("task.assigned", TASK, assigned);

        var row = db.queryForMap("SELECT * FROM notifications");
        assertThat(row).containsEntry("USER_ID", MINH).containsEntry("TYPE", "TASK_ASSIGNED")
                .containsEntry("TITLE", "Bạn được giao việc: Hoàn thiện màn hình biên bản")
                .containsEntry("BODY", "Bạn phụ trách việc \"Hoàn thiện màn hình biên bản\", hạn 17:00 ngày 17/12/2026"
                        + " (giờ Việt Nam). Việc được giao từ một cuộc họp của nhóm.")
                .containsEntry("LINK", "meetmate://tasks/" + TASK).containsEntry("TASK_ID", TASK)
                .containsEntry("TEAM_ID", TEAM).containsEntry("MEETING_ID", MEETING);
        var email = db.queryForMap("SELECT * FROM email_deliveries");
        assertThat(email).containsEntry("USER_ID", MINH).containsEntry("TO_EMAIL", "minh@example.com")
                .containsEntry("TEMPLATE_KEY", "task-assigned");
        assertThat(json.readValue((String) email.get("TEMPLATE_DATA"), Map.class))
                .containsEntry("dueAt", "17:00 ngày 17/12/2026 (giờ Việt Nam)").containsEntry("fromMeeting", true)
                .containsEntry("link", "meetmate://tasks/" + TASK);
    }

    @Test
    void reassignmentTellsBothPeopleButOnlyEmailsTheNewOne() throws Exception {
        consume("task.assigned", TASK, event("task.assigned", node -> node.put("assigneeId", HA)
                .put("previousAssigneeId", MINH).put("reason", "REASSIGNED").putNull("dueAt").putNull("meetingId")));

        List<Map<String, Object>> rows = db.queryForList("SELECT user_id, title, body FROM notifications ORDER BY user_id");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(MINH, HA);
        assertThat(rows.get(0)).containsEntry("TITLE", "Việc đã được chuyển cho người khác: Hoàn thiện màn hình biên bản");
        assertThat(rows.get(1)).containsEntry("BODY", "Bạn phụ trách việc \"Hoàn thiện màn hình biên bản\", không có hạn.");
        assertThat(db.queryForList("SELECT user_id FROM email_deliveries", String.class)).containsExactly(HA);

        // Bỏ trống người phụ trách: người cũ nhận câu khác.
        consume("task.assigned", TASK, event("task.assigned", node -> node.putNull("assigneeId")
                .put("previousAssigneeId", MINH).put("reason", "REASSIGNED")));
        assertThat(db.queryForList("SELECT title FROM notifications WHERE user_id = ? ORDER BY created_at, title",
                String.class, MINH)).contains("Bạn không còn phụ trách việc: Hoàn thiện màn hình biên bản");
    }

    @Test
    void selfAssignmentAndMemberRemovalAreSilent() throws Exception {
        consume("task.assigned", TASK, event("task.assigned", node -> node.put("assignedBy", MINH)));
        consume("task.assigned", TASK, event("task.assigned", node -> node.putNull("assigneeId")
                .put("previousAssigneeId", MINH).putNull("assignedBy").put("reason", "MEMBER_REMOVED")));

        assertThat(count("notifications")).isZero();
        assertThat(count("processed_events")).isEqualTo(2);
        assertThatThrownBy(() -> consume("task.assigned", TASK,
                event("task.assigned", node -> node.put("reason", "TRANSFERRED"))))
                .isInstanceOf(InvalidEventException.class);
    }

    @Test
    void doneNotifiesMeetingHostOrCreatorButNotTheActor() throws Exception {
        consume("task.status-changed", TASK, NotificationTestSupport.sample("task.status-changed"));
        var row = db.queryForMap("SELECT user_id, type, title, link FROM notifications");
        assertThat(row).containsEntry("USER_ID", LAN).containsEntry("TYPE", "TASK_DONE")
                .containsEntry("TITLE", "Việc đã hoàn thành: Hoàn thiện màn hình biên bản")
                .containsEntry("LINK", "meetmate://tasks/" + TASK);
        assertThat(count("email_deliveries")).isZero();

        // Việc thủ công không có cuộc họp nguồn: báo người tạo.
        consume("task.status-changed", TASK, event("task.status-changed", node -> node.putNull("meetingId")
                .putNull("meetingHostId").put("createdBy", HA)));
        // Chủ trì tự hoàn thành: không báo ai.
        consume("task.status-changed", TASK, event("task.status-changed", node -> node.put("changedBy", LAN)));
        // Chuyển khác không tạo thông báo.
        consume("task.status-changed", TASK, event("task.status-changed", node -> node.put("fromStatus", "OPEN")
                .put("toStatus", "IN_PROGRESS")));
        assertThat(db.queryForList("SELECT user_id FROM notifications ORDER BY user_id", String.class))
                .containsExactly(LAN, HA);
    }

    @Test
    void cancellationTellsAssigneeWithReasonInAppOnly() throws Exception {
        consume("task.status-changed", TASK, event("task.status-changed", node -> node.put("fromStatus", "OPEN")
                .put("toStatus", "CANCELLED").put("changedBy", LAN).put("reason", " Đổi kế hoạch ")));

        var row = db.queryForMap("SELECT user_id, type, title, body, task_id FROM notifications");
        assertThat(row).containsEntry("USER_ID", MINH).containsEntry("TYPE", "TASK_ASSIGNED")
                .containsEntry("TITLE", "Việc đã bị hủy: Hoàn thiện màn hình biên bản")
                .containsEntry("BODY", "Việc \"Hoàn thiện màn hình biên bản\" bạn phụ trách đã bị hủy. Lý do: Đổi kế hoạch")
                .containsEntry("TASK_ID", TASK);
        assertThat(count("email_deliveries")).isZero();
    }

    @Test
    void dueSoonRemindsAssigneeOnceInGroupTimezone() throws Exception {
        String due = NotificationTestSupport.sample("task.due-soon");
        consume("task.due-soon", TASK, due);
        consume("task.due-soon", TASK, due);

        var row = db.queryForMap("SELECT user_id, type, title, body, link, task_id FROM notifications");
        assertThat(row).containsEntry("USER_ID", MINH).containsEntry("TYPE", "TASK_DUE_SOON")
                .containsEntry("TITLE", "Sắp đến hạn: Hoàn thiện màn hình biên bản")
                .containsEntry("BODY", "Việc \"Hoàn thiện màn hình biên bản\" bạn phụ trách đến hạn lúc 17:00 ngày 17/12/2026.")
                .containsEntry("LINK", "meetmate://tasks/" + TASK).containsEntry("TASK_ID", TASK);
        var email = db.queryForMap("SELECT user_id, type, template_key, template_data FROM email_deliveries");
        assertThat(email).containsEntry("USER_ID", MINH).containsEntry("TYPE", "TASK_DUE_SOON")
                .containsEntry("TEMPLATE_KEY", "task-due-soon");
        assertThat(json.readValue((String) email.get("TEMPLATE_DATA"), Map.class))
                .containsEntry("dueAt", "17:00 ngày 17/12/2026").containsEntry("assignee", true);

        // Múi giờ nhóm khác thì hạn theo múi giờ đó.
        consume("task.due-soon", TASK, event("task.due-soon", node -> node.put("timezone", "Asia/Tokyo")));
        assertThat(db.queryForList("SELECT body FROM notifications ORDER BY created_at, body", String.class))
                .anyMatch(body -> body.endsWith("đến hạn lúc 19:00 ngày 17/12/2026."));
    }

    @Test
    void overdueTellsAssigneeAndMeetingHostOrCreator() throws Exception {
        consume("task.overdue", TASK, NotificationTestSupport.sample("task.overdue"));

        List<Map<String, Object>> rows = db.queryForList(
                "SELECT user_id, type, title FROM notifications ORDER BY user_id");
        assertThat(rows).extracting(row -> row.get("USER_ID")).containsExactly(LAN, MINH);
        assertThat(rows).extracting(row -> row.get("TYPE")).containsOnly("TASK_OVERDUE");
        assertThat(rows.get(0)).containsEntry("TITLE", "Việc quá hạn: Hoàn thiện màn hình biên bản");
        assertThat(rows.get(1)).containsEntry("TITLE", "Đã quá hạn: Hoàn thiện màn hình biên bản");
        assertThat(db.queryForList("SELECT user_id FROM email_deliveries ORDER BY user_id", String.class))
                .containsExactly(LAN, MINH);

        // Việc không có cuộc họp nguồn: báo người tạo. Người tạo cũng là người phụ trách: chỉ một thông báo.
        consume("task.overdue", TASK, event("task.overdue", node -> node.putNull("meetingId")
                .putNull("meetingHostId").put("createdBy", HA)));
        consume("task.overdue", TASK, event("task.overdue", node -> node.putNull("meetingHostId")
                .put("createdBy", MINH)));
        assertThat(db.queryForList("SELECT user_id FROM notifications ORDER BY user_id", String.class))
                .containsExactly(LAN, MINH, MINH, MINH, HA);
    }

    @Test
    void dueRemindersFollowEmailPreferenceAndRejectBrokenPayloads() throws Exception {
        db.update("INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled, "
                + "updated_at) VALUES (?, 'TASK_DUE_SOON', FALSE, TRUE, ?)", MINH, Timestamp.from(Instant.now()));
        consume("task.due-soon", TASK, NotificationTestSupport.sample("task.due-soon"));
        assertThat(count("notifications")).isEqualTo(1);
        assertThat(count("email_deliveries")).isZero();

        assertThatThrownBy(() -> consume("task.due-soon", TASK,
                event("task.due-soon", node -> node.put("timezone", "Sao/Hoa"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("task.overdue", TASK, event("task.overdue", node -> node.putNull("dueAt"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("task.overdue", TASK, NotificationTestSupport.sample("task.due-soon")))
                .isInstanceOf(InvalidEventException.class);
        assertThat(count("processed_events")).isEqualTo(1);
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
}
