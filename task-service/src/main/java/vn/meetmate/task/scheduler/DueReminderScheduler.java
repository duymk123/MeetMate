package vn.meetmate.task.scheduler;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.meetmate.task.service.DueReminderService;

/** UC-TASK-07: mỗi 15 phút nhắc việc sắp tới hạn, rồi báo việc quá hạn. */
@Component
public class DueReminderScheduler {
    private static final Logger log = LoggerFactory.getLogger(DueReminderScheduler.class);

    private final DueReminderService reminders;

    public DueReminderScheduler(DueReminderService reminders) {
        this.reminders = reminders;
    }

    @Scheduled(fixedDelayString = "${meetmate.reminders.scan-delay-ms:900000}",
            initialDelayString = "${meetmate.reminders.initial-delay-ms:60000}")
    public void scan() {
        try {
            int dueSoon = reminders.remindDueSoon();
            int overdue = reminders.reportOverdue();
            if (dueSoon > 0 || overdue > 0) {
                log.info("Queued {} due-soon and {} overdue reminders", dueSoon, overdue);
            }
        } catch (RuntimeException error) {
            // DB chưa sẵn sàng: bỏ lượt này, lượt sau thử lại.
            log.warn("Due reminder scan failed: {}", error.getClass().getSimpleName());
        }
    }
}
