package vn.meetmate.notification.service;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.common.Actor;
import vn.meetmate.notification.common.BusinessRole;
import vn.meetmate.notification.common.ServiceCaller;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** UC-NOTI-01 REST: danh sách, unread-count, read, read-all (notification-service-openapi.yaml). */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:notificationapi;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.reminders.scan-delay-ms=3600000", "meetmate.cleanup.cron=-"})
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NotificationApiTest {
    static final Instant NOW = Instant.parse("2026-12-15T03:00:00Z");
    static final UUID LAN = UUID.fromString("11111111-1111-4111-8111-111111111111");
    static final UUID MINH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    static final String MEETING = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        NotificationTestSupport.MutableClock testClock() {
            return new NotificationTestSupport.MutableClock(NOW);
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired RetentionCleaner cleaner;
    @MockitoBean UserProfiles profiles;
    @MockitoBean JavaMailSender mail;

    @BeforeAll
    void schema() throws IOException {
        NotificationTestSupport.createSchema(db);
    }

    @BeforeEach
    void clean() {
        NotificationTestSupport.clear(db);
    }

    /** Thông báo tạo cách NOW minutesAgo phút. */
    private UUID notification(UUID userId, long minutesAgo, boolean read, boolean expired) {
        UUID id = UUID.randomUUID();
        Instant created = expired ? NOW.minus(Duration.ofDays(91)) : NOW.minus(Duration.ofMinutes(minutesAgo));
        db.update("""
                INSERT INTO notifications (id, user_id, type, title, body, link, team_id, meeting_id, source_message_id,
                                           read_at, created_at, expires_at)
                VALUES (?, ?, 'MEETING_SCHEDULED', ?, 'Nội dung', ?, NULL, ?, ?, ?, ?, ?)
                """, id.toString(), userId.toString(), "Thông báo " + minutesAgo, "meetmate://meetings/" + MEETING,
                MEETING, UUID.randomUUID().toString(), read ? Timestamp.from(created) : null, Timestamp.from(created),
                Timestamp.from(expired ? NOW.minusSeconds(1) : created.plus(Duration.ofDays(90))));
        return id;
    }

    @Test
    void listIsNewestFirstPagedAndOnlyMine() throws Exception {
        UUID newest = notification(LAN, 1, false, false);
        notification(LAN, 2, true, false);
        notification(LAN, 3, false, false);
        notification(LAN, 0, false, true); // hết hạn
        notification(MINH, 0, false, false);

        mvc.perform(get("/api/v1/notifications").param("size", "2").with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].notificationId").value(newest.toString()))
                .andExpect(jsonPath("$.content[0].type").value("MEETING_SCHEDULED"))
                .andExpect(jsonPath("$.content[0].meetingId").value(MEETING))
                .andExpect(jsonPath("$.content[0].teamId").doesNotExist())
                .andExpect(jsonPath("$.content[0].read").value(false))
                .andExpect(jsonPath("$.content[0].createdAt").value("2026-12-15T02:59:00Z"))
                .andExpect(jsonPath("$.content[1].read").value(true))
                .andExpect(jsonPath("$.page.size").value(2)).andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.totalElements").value(3)).andExpect(jsonPath("$.page.totalPages").value(2));
        mvc.perform(get("/api/v1/notifications").param("page", "5").with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(0))).andExpect(jsonPath("$.page.totalElements").value(3));
    }

    @Test
    void unreadOnlyAndAfterFilter() throws Exception {
        notification(LAN, 1, false, false);
        notification(LAN, 2, true, false);
        notification(LAN, 10, false, false);

        mvc.perform(get("/api/v1/notifications").param("unreadOnly", "true").with(user(LAN)))
                .andExpect(jsonPath("$.content", hasSize(2)));
        mvc.perform(get("/api/v1/notifications").param("after", "2026-12-15T02:55:00Z").with(user(LAN)))
                .andExpect(jsonPath("$.content", hasSize(2)));
        mvc.perform(get("/api/v1/notifications/unread-count").with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.unread").value(2));
    }

    @Test
    void markReadIsIdempotentAndHidesOthers() throws Exception {
        UUID mine = notification(LAN, 1, false, false);
        UUID theirs = notification(MINH, 1, false, false);

        mvc.perform(post("/api/v1/notifications/" + mine + "/read").with(user(LAN))).andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/notifications/" + mine + "/read").with(user(LAN))).andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/notifications/" + theirs + "/read").with(user(LAN)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(post("/api/v1/notifications/" + UUID.randomUUID() + "/read").with(user(LAN)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/notifications/unread-count").with(user(LAN))).andExpect(jsonPath("$.unread").value(0));
        mvc.perform(get("/api/v1/notifications/unread-count").with(user(MINH))).andExpect(jsonPath("$.unread").value(1));
    }

    @Test
    void readAllCountsOnlyUnreadOfMine() throws Exception {
        notification(LAN, 1, false, false);
        notification(LAN, 2, false, false);
        notification(LAN, 3, true, false);
        notification(MINH, 1, false, false);

        mvc.perform(post("/api/v1/notifications/read-all").with(user(LAN))).andExpect(status().isOk())
                .andExpect(jsonPath("$.updated").value(2));
        mvc.perform(post("/api/v1/notifications/read-all").with(user(LAN))).andExpect(jsonPath("$.updated").value(0));
        mvc.perform(get("/api/v1/notifications/unread-count").with(user(MINH))).andExpect(jsonPath("$.unread").value(1));
    }

    @Test
    void retentionCleanerRemovesOnlyExpiredRows() {
        UUID expired = notification(LAN, 0, true, true);
        UUID kept = notification(LAN, 1, false, false);
        for (Object[] email : new Object[][]{{"old", NOW.minus(Duration.ofDays(31))}, {"new", NOW.minus(Duration.ofDays(29))}}) {
            db.update("""
                    INSERT INTO email_deliveries (id, user_id, to_email, type, template_key, template_data, source_message_id,
                                                  status, attempts, next_attempt_at, sent_at, created_at, updated_at)
                    VALUES (?, ?, ?, 'MEETING_SCHEDULED', 'meeting-scheduled', '{}', ?, 'SENT', 1, ?, ?, ?, ?)
                    """, UUID.randomUUID().toString(), LAN.toString(), email[0] + "@example.com",
                    UUID.randomUUID().toString(), Timestamp.from((Instant) email[1]), Timestamp.from((Instant) email[1]),
                    Timestamp.from((Instant) email[1]), Timestamp.from((Instant) email[1]));
        }
        for (Object[] reminder : new Object[][]{{"SENT", 8L}, {"PENDING", 8L}, {"CANCELLED", 6L}}) {
            Instant at = NOW.minus(Duration.ofDays((Long) reminder[1]));
            db.update("""
                    INSERT INTO meeting_reminders (meeting_id, meeting_version, team_id, title, timezone, scheduled_start_at,
                                                   remind_at, recipient_ids, status, created_at, updated_at)
                    VALUES (?, 1, ?, 'Họp', 'Asia/Ho_Chi_Minh', ?, ?, '[]', ?, ?, ?)
                    """, UUID.randomUUID().toString(), UUID.randomUUID().toString(), Timestamp.from(at),
                    Timestamp.from(at.minus(Duration.ofMinutes(15))), reminder[0], Timestamp.from(at), Timestamp.from(at));
        }

        cleaner.clean();

        assertThat(db.queryForList("SELECT id FROM notifications", String.class)).containsExactly(kept.toString())
                .doesNotContain(expired.toString());
        assertThat(db.queryForList("SELECT to_email FROM email_deliveries", String.class)).containsExactly("new@example.com");
        assertThat(db.queryForList("SELECT status FROM meeting_reminders", String.class))
                .containsExactlyInAnyOrder("PENDING", "CANCELLED");
    }

    @Test
    void invalidParametersAndCallersAreRejected() throws Exception {
        mvc.perform(get("/api/v1/notifications").param("size", "101").with(user(LAN)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        mvc.perform(get("/api/v1/notifications").param("page", "-1").with(user(LAN)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/notifications").param("after", "hôm qua").with(user(LAN)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/notifications/abc/read").with(user(LAN))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/notifications").with(authentication(new UsernamePasswordAuthenticationToken(
                new ServiceCaller("meetmate-meeting-service"), null, List.of(new SimpleGrantedAuthority("ROLE_SVC_MEETING"))))))
                .andExpect(status().isForbidden());
    }

    private static RequestPostProcessor user(UUID userId) {
        return authentication(new UsernamePasswordAuthenticationToken(new Actor(userId, BusinessRole.USER, null), null,
                List.of(new SimpleGrantedAuthority("ROLE_USER"))));
    }
}
