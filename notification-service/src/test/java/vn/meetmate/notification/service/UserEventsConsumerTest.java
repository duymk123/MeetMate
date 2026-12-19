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
import vn.meetmate.notification.messaging.InvalidEventException;
import vn.meetmate.notification.messaging.TeamEventsListener;
import vn.meetmate.notification.messaging.UserEventsListener;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** NEN-NOTI-01: user.registered dựng user_directory và báo lời mời nhóm gửi trước khi có tài khoản. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:userevents;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class UserEventsConsumerTest {
    static final Instant NOW = Instant.parse("2026-12-13T02:10:05Z");
    static final String MINH = "22222222-2222-4222-8222-222222222222";
    static final String TEAM = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        NotificationTestSupport.MutableClock testClock() {
            return new NotificationTestSupport.MutableClock(NOW);
        }
    }

    @Autowired UserEventsListener users;
    @Autowired TeamEventsListener teams;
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
    }

    private void registered(String body) {
        users.onMessage(new ConsumerRecord<>("user.registered", 0, 0, MINH, body));
    }

    private String event(String topic, Consumer<ObjectNode> change) throws IOException {
        ObjectNode node = (ObjectNode) json.readTree(NotificationTestSupport.sample(topic));
        node.put("messageId", UUID.randomUUID().toString());
        change.accept(node);
        return json.writeValueAsString(node);
    }

    /** Lời mời gửi tới minh@example.com lúc chưa có tài khoản. */
    private void invite(String teamId, String teamName, Instant at) throws IOException {
        clock.set(at);
        teams.onMessage(new ConsumerRecord<>("team.member-invited", 0, 0, teamId, event("team.member-invited", node -> {
            node.put("teamId", teamId);
            node.put("teamName", teamName);
            node.put("email", "Minh@Example.com");
        })));
        clock.set(NOW);
    }

    @Test
    void registrationFillsDirectoryWithLowercaseEmail() throws Exception {
        registered(event("user.registered", node -> node.put("email", " Minh@Example.COM ")));

        var row = db.queryForMap("SELECT * FROM user_directory");
        assertThat(row).containsEntry("USER_ID", MINH).containsEntry("EMAIL", "minh@example.com")
                .containsEntry("DISPLAY_NAME", "Minh");
        assertThat(count("notifications")).isZero();
    }

    @Test
    void registrationOverwritesProfileCachedFromAuth() throws Exception {
        db.update("INSERT INTO user_directory (user_id, email, display_name, synced_at) VALUES (?, 'old@example.com', 'Cũ', ?)",
                MINH, Timestamp.from(NOW.plusSeconds(60)));

        registered(NotificationTestSupport.sample("user.registered"));

        assertThat(db.queryForMap("SELECT email, display_name FROM user_directory"))
                .containsEntry("EMAIL", "minh@example.com").containsEntry("DISPLAY_NAME", "Minh");
    }

    @Test
    void pendingInvitationsBecomeOneNotificationPerTeamOnlyOnce() throws Exception {
        String other = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
        invite(TEAM, "Nhóm đồ án MeetMate", NOW.minus(Duration.ofDays(2)));
        invite(TEAM, "Nhóm đồ án MeetMate", NOW.minus(Duration.ofDays(1))); // gửi lại
        invite(other, "Nhóm cũ", NOW.minus(Duration.ofDays(8))); // quá 7 ngày (V05)
        assertThat(count("notifications")).isZero();

        String body = NotificationTestSupport.sample("user.registered");
        registered(body);
        registered(body);
        registered(event("user.registered", node -> { })); // message khác, cùng người

        var rows = db.queryForList("SELECT * FROM notifications");
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("USER_ID", MINH).containsEntry("TYPE", "TEAM_INVITED")
                .containsEntry("TEAM_ID", TEAM).containsEntry("LINK", "meetmate://teams")
                .containsEntry("TITLE", "Lời mời vào nhóm Nhóm đồ án MeetMate");
        assertThat(count("processed_events")).isEqualTo(5);
    }

    @Test
    void invalidContractIsRejectedWithoutWriting() throws Exception {
        assertThatThrownBy(() -> registered(event("user.registered", node -> node.remove("email"))))
                .isInstanceOf(InvalidEventException.class);
        assertThatThrownBy(() -> users.onMessage(new ConsumerRecord<>("user.registered", 0, 0,
                UUID.randomUUID().toString(), NotificationTestSupport.sample("user.registered"))))
                .isInstanceOf(InvalidEventException.class);
        assertThat(count("user_directory")).isZero();
        assertThat(count("processed_events")).isZero();
    }

    private int count(String table) {
        return db.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }
}
