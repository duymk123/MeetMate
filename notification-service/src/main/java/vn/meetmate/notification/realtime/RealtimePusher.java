package vn.meetmate.notification.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.meetmate.notification.service.NotificationWriter.NotificationCreated;

/**
 * Đẩy thông báo mới tới /user/queue/notifications sau khi transaction commit (UC-NOTI-01 bước 2). Đẩy lỗi chỉ log:
 * thông báo đã lưu, desktop nạp bù qua REST khi mở app hoặc nối lại. Log không ghi tiêu đề, nội dung (P13).
 */
@Component
public class RealtimePusher {
    public static final String QUEUE = "/queue/notifications";
    private static final Logger log = LoggerFactory.getLogger(RealtimePusher.class);

    private final SimpMessagingTemplate messaging;

    public RealtimePusher(SimpMessagingTemplate messaging) {
        this.messaging = messaging;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCreated(NotificationCreated created) {
        try {
            messaging.convertAndSendToUser(created.userId().toString(), QUEUE, created.notification());
        } catch (RuntimeException error) {
            log.warn("Không đẩy được thông báo {}: {}", created.notification().notificationId(),
                    error.getClass().getSimpleName());
        }
    }
}
