package vn.meetmate.notification.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.notification.common.NotificationType;
import vn.meetmate.notification.repository.MeetingReminderQueries;
import vn.meetmate.notification.repository.MeetingReminderQueries.Reminder;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;

import static vn.meetmate.notification.service.RecipientEmails.limit;

/**
 * Gửi MEETING_REMINDER 15 phút trước giờ họp, chỉ trong app (08-notification.md). Mỗi lời nhắc một transaction: khóa
 * dòng PENDING đến hạn bằng FOR UPDATE SKIP LOCKED, tạo thông báo cho mọi người được mời, đặt SENT. Đã qua giờ họp
 * mới chạy tới (service tắt lâu) thì đặt SKIPPED, không nhắc muộn.
 */
@Component
public class MeetingReminderScheduler {
    private static final Logger log = LoggerFactory.getLogger(MeetingReminderScheduler.class);
    private static final int BATCH = 20;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final MeetingReminderQueries reminders;
    private final NotificationWriter writer;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public MeetingReminderScheduler(MeetingReminderQueries reminders, NotificationWriter writer,
                                    PlatformTransactionManager manager, Clock clock) {
        this.reminders = reminders;
        this.writer = writer;
        this.transaction = new TransactionTemplate(manager);
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${meetmate.reminders.scan-delay-ms:30000}",
            initialDelayString = "${meetmate.reminders.scan-delay-ms:30000}")
    public void sendDue() {
        for (int done = 0; done < BATCH; done++) {
            if (!Boolean.TRUE.equals(transaction.execute(status -> sendNext()))) return;
        }
    }

    /** @return false khi không còn lời nhắc đến hạn */
    boolean sendNext() {
        Instant now = clock.instant();
        Optional<Reminder> due = reminders.lockNextDue(now);
        if (due.isEmpty()) return false;
        Reminder reminder = due.get();
        if (!now.isBefore(reminder.scheduledStartAt())) {
            reminders.finish(reminder.meetingId(), "SKIPPED", now);
            log.info("Bỏ lời nhắc quá giờ của cuộc họp {}", reminder.meetingId());
            return true;
        }
        // Cùng cuộc họp, cùng version thì cùng nguồn: chạy lại sau lỗi không tạo thông báo trùng.
        UUID source = UUID.nameUUIDFromBytes(("meeting-reminder:" + reminder.meetingId() + ":"
                + reminder.meetingVersion()).getBytes(StandardCharsets.UTF_8));
        String start = TIME.withZone(zone(reminder.timezone())).format(reminder.scheduledStartAt());
        for (UUID userId : reminder.recipientIds()) {
            writer.createIfAbsent(new NewNotification(userId, NotificationType.MEETING_REMINDER,
                    limit("Sắp đến giờ họp: " + reminder.title(), 200),
                    limit("Cuộc họp \"" + reminder.title() + "\" bắt đầu lúc " + start + ".", 500),
                    "meetmate://meetings/" + reminder.meetingId(), reminder.teamId(), reminder.meetingId(), source),
                    now);
        }
        reminders.finish(reminder.meetingId(), "SENT", now);
        return true;
    }

    private static ZoneId zone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException error) {
            return ZoneOffset.UTC;
        }
    }
}
