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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.exception.BusinessException;
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.TeamEventsListener;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** UC-TEAM-02 bước 4 và thông báo nhóm (08-notification.md), chạy với message mẫu của docs/kafka/samples. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:teamevents;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TeamEventsConsumerTest {
    static final Instant NOW = Instant.parse("2026-12-13T02:10:05Z");
    static final String TEAM = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
    static final String OWNER = "11111111-1111-4111-8111-111111111111";
    static final String MEMBER = "33333333-3333-4333-8333-333333333333";

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        NotificationTestSupport.MutableClock testClock() {
            return new NotificationTestSupport.MutableClock(NOW);
        }
    }

    @Autowired TeamEventsListener listener;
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
        reset(profiles);
    }

    private void consume(String topic, String body) {
        listener.onMessage(new ConsumerRecord<>(topic, 0, 0, TEAM, body));
    }

    /** Message mẫu với vài trường đổi; mỗi lần gọi một messageId mới trừ khi ghi đè. */
    private String event(String topic, Consumer<ObjectNode> change) throws IOException {
        ObjectNode node = (ObjectNode) json.readTree(NotificationTestSupport.sample(topic));
        node.put("messageId", UUID.randomUUID().toString());
        change.accept(node);
        return json.writeValueAsString(node);
    }

    private void knownUser(String userId, String email) {
        db.update("INSERT INTO user_directory (user_id, email, display_name, synced_at) VALUES (?, ?, 'Người dùng', ?)",
                userId, email, Timestamp.from(NOW));
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private Map<String, Object> templateData(Map<String, Object> row) throws IOException {
        return json.readValue((String) row.get("TEMPLATE_DATA"), Map.class);
    }

    @Test
    void invitationToExistingAccountCreatesInAppNotificationAndEmailOnce() throws Exception {
        knownUser(MEMBER, "ha@example.com");
        String sample = NotificationTestSupport.sample("team.member-invited");
        consume("team.member-invited", sample);
        consume("team.member-invited", sample);

        var notification = db.queryForMap("SELECT * FROM notifications");
        assertThat(notification).containsEntry("USER_ID", MEMBER).containsEntry("TYPE", "TEAM_INVITED")
                .containsEntry("LINK", "meetmate://teams").containsEntry("TEAM_ID", TEAM)
                .containsEntry("SOURCE_MESSAGE_ID", "00000000-0000-4000-8000-000000000201")
                .containsEntry("TITLE", "Lời mời vào nhóm Nhóm đồ án MeetMate")
                .containsEntry("BODY", "Lan mời bạn tham gia nhóm Nhóm đồ án MeetMate.");
        assertThat(((Timestamp) notification.get("EXPIRES_AT")).toInstant()).isEqualTo(NOW.plus(Duration.ofDays(90)));
        var email = db.queryForMap("SELECT * FROM email_deliveries");
        assertThat(email).containsEntry("NOTIFICATION_ID", notification.get("ID")).containsEntry("USER_ID", MEMBER)
                .containsEntry("TO_EMAIL", "ha@example.com").containsEntry("TYPE", "TEAM_INVITED")
                .containsEntry("TEMPLATE_KEY", "team-invited").containsEntry("STATUS", "PENDING")
                .containsEntry("ATTEMPTS", 0);
        // 02:10Z là 09:10 giờ Việt Nam.
        assertThat(templateData(email)).containsEntry("expiresAt", "09:10 ngày 20/12/2026")
                .containsEntry("hasAccount", true).containsEntry("teamName", "Nhóm đồ án MeetMate")
                .containsEntry("link", "meetmate://teams");
        assertThat(count("processed_events")).isEqualTo(1);
    }

    @Test
    void invitationToNewEmailOnlySendsEmail() throws Exception {
        consume("team.member-invited", event("team.member-invited", node -> node.put("email", "Moi@Example.com")));
        assertThat(count("notifications")).isZero();
        var email = db.queryForMap("SELECT * FROM email_deliveries");
        assertThat(email).containsEntry("TO_EMAIL", "moi@example.com").containsEntry("USER_ID", null)
                .containsEntry("NOTIFICATION_ID", null);
        assertThat(templateData(email)).containsEntry("hasAccount", false).containsEntry("email", "moi@example.com");
        verifyNoInteractions(profiles);
    }

    @Test
    void ownerHearsAboutNewMemberAndGetsEmailOnlyWhenEnabled() throws Exception {
        consume("team.member-joined", NotificationTestSupport.sample("team.member-joined"));
        var notification = db.queryForMap("SELECT * FROM notifications");
        assertThat(notification).containsEntry("USER_ID", OWNER).containsEntry("TYPE", "TEAM_MEMBER_JOINED")
                .containsEntry("LINK", "meetmate://teams/" + TEAM)
                .containsEntry("BODY", "Hà đã tham gia nhóm Nhóm đồ án MeetMate.");
        assertThat(count("email_deliveries")).isZero();

        knownUser(OWNER, "lan@example.com");
        db.update("""
                INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled, updated_at)
                VALUES (?, 'TEAM_MEMBER_JOINED', TRUE, TRUE, ?)""", OWNER, Timestamp.from(NOW));
        consume("team.member-joined", event("team.member-joined", node -> {}));
        assertThat(db.queryForMap("SELECT * FROM email_deliveries")).containsEntry("TO_EMAIL", "lan@example.com")
                .containsEntry("TEMPLATE_KEY", "team-member-joined").containsEntry("USER_ID", OWNER);

        // Người tạo nhóm không tự nhận thông báo về chính mình.
        consume("team.member-joined", event("team.member-joined", node -> node.put("userId", OWNER)
                .put("joinedVia", "CREATOR").putNull("invitationId")));
        assertThat(count("notifications")).isEqualTo(2);
        verifyNoInteractions(profiles);
    }

    @Test
    void removedMemberIsNotifiedAndEmailComesFromAuthWhenDirectoryMisses() throws Exception {
        UUID member = UUID.fromString(MEMBER);
        when(profiles.find(member)).thenReturn(Optional.of(new UserProfiles.Profile(member, "Ha@Example.com", "Hà")));
        consume("team.member-removed", NotificationTestSupport.sample("team.member-removed"));

        assertThat(db.queryForMap("SELECT * FROM notifications")).containsEntry("USER_ID", MEMBER)
                .containsEntry("TYPE", "TEAM_MEMBER_REMOVED").containsEntry("LINK", "meetmate://teams");
        assertThat(db.queryForMap("SELECT * FROM email_deliveries")).containsEntry("TO_EMAIL", "ha@example.com")
                .containsEntry("TEMPLATE_KEY", "team-member-removed");
        assertThat(db.queryForMap("SELECT * FROM user_directory")).containsEntry("USER_ID", MEMBER)
                .containsEntry("EMAIL", "ha@example.com").containsEntry("DISPLAY_NAME", "Hà");

        // Lần sau đã có trong user_directory thì không hỏi auth-service nữa.
        consume("team.member-removed", event("team.member-removed", node -> {}));
        verify(profiles, times(1)).find(any());
        assertThat(count("email_deliveries")).isEqualTo(2);
    }

    @Test
    void leavingOrDisabledEmailOrUnknownUserSkipsWhatItShould() throws Exception {
        consume("team.member-removed", event("team.member-removed", node -> node.put("reason", "LEFT")
                .put("removedBy", MEMBER)));
        assertThat(count("notifications")).isZero();
        assertThat(count("processed_events")).isEqualTo(1);

        db.update("""
                INSERT INTO notification_preferences (user_id, type, email_enabled, os_notification_enabled, updated_at)
                VALUES (?, 'TEAM_MEMBER_REMOVED', FALSE, TRUE, ?)""", MEMBER, Timestamp.from(NOW));
        consume("team.member-removed", event("team.member-removed", node -> {}));
        assertThat(count("notifications")).isEqualTo(1);
        assertThat(count("email_deliveries")).isZero();

        // auth-service không còn người này: giữ thông báo trong app, bỏ email.
        String stranger = UUID.randomUUID().toString();
        when(profiles.find(any())).thenReturn(Optional.empty());
        consume("team.member-removed", event("team.member-removed", node -> node.put("userId", stranger)));
        assertThat(count("notifications")).isEqualTo(2);
        assertThat(count("email_deliveries")).isZero();
        verify(profiles).find(UUID.fromString(stranger));
    }

    @Test
    void authOutageRollsBackSoTheRetryCanSucceed() throws Exception {
        String body = NotificationTestSupport.sample("team.member-removed");
        when(profiles.find(any())).thenThrow(new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, "x"));
        assertThatThrownBy(() -> consume("team.member-removed", body)).isInstanceOf(BusinessException.class);
        assertThat(count("processed_events") + count("notifications") + count("email_deliveries")).isZero();

        reset(profiles);
        knownUser(MEMBER, "ha@example.com");
        consume("team.member-removed", body);
        assertThat(count("notifications")).isEqualTo(1);
        assertThat(count("email_deliveries")).isEqualTo(1);
    }

    @Test
    void rejectsMessagesOutsideTheContract() throws Exception {
        String joined = NotificationTestSupport.sample("team.member-joined");
        // eventType không khớp topic.
        assertThatThrownBy(() -> consume("team.member-invited", joined)).isInstanceOf(InvalidEventException.class);
        // Kafka key khác teamId.
        assertThatThrownBy(() -> listener.onMessage(new ConsumerRecord<>("team.member-joined", 0, 0,
                UUID.randomUUID().toString(), joined))).isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("team.member-joined", event("team.member-joined", node -> node.remove("teamName"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("team.member-removed", event("team.member-removed", node -> node.put("reason", "KICKED"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("team.member-removed", event("team.member-removed", node -> node.put("userId", "33333333"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("team.member-invited", event("team.member-invited", node -> node.putNull("resend"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> consume("team.member-invited", "{not json")).isInstanceOf(InvalidEventException.class);
        assertThat(count("processed_events")).isZero();

        // Trường lạ bị bỏ qua để producer thêm trường mới không làm vỡ consumer.
        consume("team.member-joined", event("team.member-joined", node -> node.put("avatarUrl", "x")));
        assertThat(count("notifications")).isEqualTo(1);
    }
}
