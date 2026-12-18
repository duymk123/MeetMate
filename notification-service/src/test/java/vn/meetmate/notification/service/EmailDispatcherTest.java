package vn.meetmate.notification.service;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import vn.meetmate.notification.client.UserProfiles;
import vn.meetmate.notification.messaging.TeamEventsListener;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** BR-NOTI-04: gửi email đến hạn, thử lại sau 1, 2, 4, 8 phút, lần thứ 5 vẫn lỗi thì FAILED. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:emaildispatch;MODE=MySQL;DB_CLOSE_DELAY=-1", "spring.datasource.username=sa",
        "spring.datasource.password=", "spring.jpa.hibernate.ddl-auto=none", "spring.flyway.enabled=false",
        "meetmate.kafka.listener-auto-startup=false", "meetmate.mail.dispatch-delay-ms=3600000",
        "meetmate.mail.from=noreply@meetmate.test"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EmailDispatcherTest {
    static final Instant NOW = Instant.parse("2026-12-13T02:10:05Z");

    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        NotificationTestSupport.MutableClock testClock() {
            return new NotificationTestSupport.MutableClock(NOW);
        }
    }

    @Autowired EmailDispatcher dispatcher;
    @Autowired TeamEventsListener listener;
    @Autowired NotificationTestSupport.MutableClock clock;
    @Autowired JdbcTemplate db;
    @MockitoBean JavaMailSender mail;
    @MockitoBean UserProfiles profiles;

    @BeforeAll
    void schema() throws IOException {
        NotificationTestSupport.createSchema(db);
    }

    @BeforeEach
    void clean() {
        NotificationTestSupport.clear(db);
        clock.set(NOW);
        reset(mail);
        when(mail.createMimeMessage()).thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
    }

    private void invite() throws IOException {
        listener.onMessage(new ConsumerRecord<>("team.member-invited", 0, 0, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                NotificationTestSupport.sample("team.member-invited")));
    }

    private java.util.Map<String, Object> delivery() {
        return db.queryForMap("SELECT status, attempts, last_error, next_attempt_at, sent_at FROM email_deliveries");
    }

    @Test
    void sendsDueEmailOnceWithTemplateFilledIn() throws Exception {
        invite();
        dispatcher.dispatchDue();
        dispatcher.dispatchDue();

        var sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail, times(1)).send(sent.capture());
        MimeMessage message = sent.getValue();
        assertThat(message.getAllRecipients()).extracting(Object::toString).containsExactly("ha@example.com");
        assertThat(message.getFrom()).extracting(Object::toString).containsExactly("noreply@meetmate.test");
        assertThat(message.getSubject()).isEqualTo("Lan mời bạn tham gia nhóm Nhóm đồ án MeetMate trên MeetMate");
        String html = (String) message.getContent();
        assertThat(html).contains("Nhóm đồ án MeetMate", "09:10 ngày 20/12/2026", "href=\"meetmate://teams\"",
                "đăng ký bằng đúng email", "ha@example.com");
        assertThat(delivery()).containsEntry("STATUS", "SENT").containsEntry("ATTEMPTS", 1)
                .containsEntry("LAST_ERROR", null);
        assertThat(((Timestamp) delivery().get("SENT_AT")).toInstant()).isEqualTo(NOW);
    }

    @Test
    void escapesValuesFromTheEvent() throws Exception {
        db.update("""
                INSERT INTO email_deliveries (id, to_email, type, template_key, template_data, source_message_id, status,
                                              attempts, next_attempt_at, created_at, updated_at)
                VALUES ('e0000000-0000-4000-8000-000000000001', 'x@example.com', 'TEAM_MEMBER_REMOVED',
                        'team-member-removed', '{"subject":"S","teamName":"<b>Nhóm</b>","link":"meetmate://teams"}',
                        '00000000-0000-4000-8000-000000000999', 'PENDING', 0, ?, ?, ?)""",
                Timestamp.from(NOW), Timestamp.from(NOW), Timestamp.from(NOW));
        dispatcher.dispatchDue();
        var sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail).send(sent.capture());
        assertThat((String) sent.getValue().getContent()).contains("&lt;b&gt;Nhóm&lt;/b&gt;").doesNotContain("<b>Nhóm</b>");
    }

    @Test
    void retriesWithBackoffThenGivesUp() throws Exception {
        doThrow(new MailSendException("smtp down")).when(mail).send(any(MimeMessage.class));
        invite();
        Instant at = NOW;
        long[] waits = {1, 2, 4, 8};
        for (int attempt = 1; attempt <= 4; attempt++) {
            dispatcher.dispatchDue();
            var row = delivery();
            assertThat(row).containsEntry("STATUS", "PENDING").containsEntry("ATTEMPTS", attempt)
                    .containsEntry("LAST_ERROR", "MailSendException");
            Instant next = ((Timestamp) row.get("NEXT_ATTEMPT_AT")).toInstant();
            assertThat(next).isEqualTo(at.plus(Duration.ofMinutes(waits[attempt - 1])));
            // Chưa tới hạn thì không gửi lại.
            clock.set(next.minusSeconds(1));
            dispatcher.dispatchDue();
            assertThat(delivery()).containsEntry("ATTEMPTS", attempt);
            at = next;
            clock.set(at);
        }
        dispatcher.dispatchDue();
        assertThat(delivery()).containsEntry("STATUS", "FAILED").containsEntry("ATTEMPTS", 5);
        clock.set(at.plus(Duration.ofHours(1)));
        dispatcher.dispatchDue();
        verify(mail, times(5)).send(any(MimeMessage.class));
    }
}
