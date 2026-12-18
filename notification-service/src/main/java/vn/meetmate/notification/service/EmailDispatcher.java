package vn.meetmate.notification.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;
import vn.meetmate.notification.repository.EmailDeliveryQueries;
import vn.meetmate.notification.repository.EmailDeliveryQueries.DueEmail;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Gửi email_deliveries đến hạn qua SMTP (UC-NOTI-02, BR-NOTI-04). Mỗi email một transaction: khóa dòng bằng
 * FOR UPDATE SKIP LOCKED để nhiều instance không gửi trùng, gửi, ghi kết quả. Lỗi thì thử lại sau 1, 2, 4, 8 phút;
 * lần thứ 5 vẫn lỗi thì FAILED. last_error chỉ ghi tên lỗi, log không ghi địa chỉ hay nội dung email.
 */
@Component
public class EmailDispatcher {
    public static final int MAX_ATTEMPTS = 5;
    private static final int BATCH = 20;
    private static final Logger log = LoggerFactory.getLogger(EmailDispatcher.class);
    private static final Locale VIETNAMESE = Locale.forLanguageTag("vi");

    private final EmailDeliveryQueries deliveries;
    private final JavaMailSender mail;
    private final ITemplateEngine templates;
    private final ObjectMapper json;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final String from;

    public EmailDispatcher(EmailDeliveryQueries deliveries, JavaMailSender mail, ITemplateEngine templates,
                           ObjectMapper json, PlatformTransactionManager manager, Clock clock,
                           @Value("${meetmate.mail.from}") String from) {
        this.deliveries = deliveries;
        this.mail = mail;
        this.templates = templates;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        this.clock = clock;
        this.from = from;
    }

    @Scheduled(fixedDelayString = "${meetmate.mail.dispatch-delay-ms}", initialDelayString = "${meetmate.mail.dispatch-delay-ms}")
    public void dispatchDue() {
        for (int sent = 0; sent < BATCH; sent++) {
            if (!Boolean.TRUE.equals(transaction.execute(status -> sendNext()))) return;
        }
    }

    /** @return false khi không còn email đến hạn */
    private boolean sendNext() {
        Instant now = clock.instant();
        Optional<DueEmail> due = deliveries.lockNextDue(now);
        if (due.isEmpty()) return false;
        DueEmail email = due.get();
        int attempts = email.attempts() + 1;
        try {
            send(email);
        } catch (MessagingException | RuntimeException error) {
            String name = error.getClass().getSimpleName();
            Instant next = attempts >= MAX_ATTEMPTS ? null : now.plus(Duration.ofMinutes(1L << (attempts - 1)));
            deliveries.markAttemptFailed(email.id(), attempts, name, next, now);
            log.warn("Gửi email {} lỗi lần {}: {}", email.id(), attempts, name);
            return true;
        }
        deliveries.markSent(email.id(), attempts, now);
        return true;
    }

    private void send(DueEmail email) throws MessagingException {
        Map<String, Object> data = read(email.templateData());
        String html = templates.process("email/" + email.templateKey(), new Context(VIETNAMESE, data));
        MimeMessage message = mail.createMimeMessage();
        MimeMessageHelper helper = new MimeMessageHelper(message, false, StandardCharsets.UTF_8.name());
        helper.setFrom(from);
        helper.setTo(email.toEmail());
        helper.setSubject(String.valueOf(data.getOrDefault("subject", "MeetMate")));
        helper.setText(html, true);
        mail.send(message);
    }

    private Map<String, Object> read(String templateData) {
        try {
            return json.readValue(templateData, new TypeReference<>() {});
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("template_data hỏng", error);
        }
    }
}
