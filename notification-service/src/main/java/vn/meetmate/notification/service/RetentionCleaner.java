package vn.meetmate.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.repository.EmailDeliveryQueries;
import vn.meetmate.notification.repository.MeetingReminderQueries;
import vn.meetmate.notification.repository.NotificationQueries;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.IntUnaryOperator;

/**
 * Dọn dữ liệu hết hạn mỗi ngày (README DB notification, mục "Dọn dữ liệu"): thông báo quá expires_at (V16, 90 ngày,
 * BR-NOTI-02), email_deliveries quá 30 ngày, lịch nhắc đã xong quá 7 ngày. Xóa theo lô để không khóa bảng lâu.
 */
@Component
public class RetentionCleaner {
    static final Duration EMAIL_RETENTION = Duration.ofDays(30);
    static final Duration REMINDER_RETENTION = Duration.ofDays(7);
    private static final int BATCH = 1_000;
    private static final Logger log = LoggerFactory.getLogger(RetentionCleaner.class);

    private final NotificationQueries notifications;
    private final EmailDeliveryQueries emails;
    private final MeetingReminderQueries reminders;
    private final Clock clock;

    public RetentionCleaner(NotificationQueries notifications, EmailDeliveryQueries emails,
                            MeetingReminderQueries reminders, Clock clock) {
        this.notifications = notifications;
        this.emails = emails;
        this.reminders = reminders;
        this.clock = clock;
    }

    /** Mặc định 03:30 giờ Việt Nam, lúc ít người dùng. */
    @Scheduled(cron = "${meetmate.cleanup.cron:0 30 3 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void clean() {
        Instant now = clock.instant();
        int deleted = drain(limit -> notifications.deleteExpired(now, limit))
                + drain(limit -> emails.deleteCreatedBefore(now.minus(EMAIL_RETENTION), limit))
                + drain(limit -> reminders.deleteFinishedBefore(now.minus(REMINDER_RETENTION), limit));
        log.info("Đã dọn {} dòng hết hạn", deleted);
    }

    /** Mỗi lô tự commit (không có transaction bao ngoài). */
    private static int drain(IntUnaryOperator batch) {
        int total = 0;
        int deleted;
        do {
            deleted = batch.applyAsInt(BATCH);
            total += deleted;
        } while (deleted == BATCH);
        return total;
    }
}
