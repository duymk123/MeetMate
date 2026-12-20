package vn.meetmate.notification.realtime;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import vn.meetmate.notification.service.NotificationWriter.NotificationCreated;

import java.util.UUID;

/**
 * Đẩy message ra hub /ws/realtime. Thông báo (UC-NOTI-01 bước 2), trạng thái cuộc họp (MINH-18), số người mất tập
 * trung (MINH-26) đẩy sau khi transaction commit, nên rollback thì desktop không nhận gì. Phiên âm (MINH-19) không lưu
 * nên đẩy ngay. Đẩy lỗi chỉ log: desktop nạp bù qua REST khi mở màn hình hoặc nối lại. Log không ghi tiêu đề, nội
 * dung, văn bản phiên âm (P13).
 */
@Component
public class RealtimePusher {
    public static final String QUEUE = "/queue/notifications";
    private static final Logger log = LoggerFactory.getLogger(RealtimePusher.class);

    private final SimpMessagingTemplate messaging;
    private final FocusLiveSequences focusSequences;

    public RealtimePusher(SimpMessagingTemplate messaging, FocusLiveSequences focusSequences) {
        this.messaging = messaging;
        this.focusSequences = focusSequences;
    }

    public static String stateTopic(UUID meetingId) {
        return "/topic/meetings/" + meetingId + "/state";
    }

    public static String transcriptTopic(UUID meetingId) {
        return "/topic/meetings/" + meetingId + "/transcript";
    }

    public static String focusTopic(UUID meetingId) {
        return "/topic/meetings/" + meetingId + "/focus";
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

    /** Service phát MeetingStateMessage bằng ApplicationEventPublisher trong transaction đã claim message Kafka. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onState(MeetingStateMessage state) {
        try {
            messaging.convertAndSend(stateTopic(state.meetingId()), state);
        } catch (RuntimeException error) {
            log.warn("Không đẩy được trạng thái {} của cuộc họp {}: {}", state.kind(), state.meetingId(),
                    error.getClass().getSimpleName());
        }
    }

    /** MINH-26: số người mất tập trung cho chủ trì, bỏ message có sequence không mới hơn bản đã đẩy. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onFocus(FocusLiveStatusMessage.Changed changed) {
        FocusLiveStatusMessage focus = changed.message();
        if (!focusSequences.advance(focus.meetingId(), changed.sequence())) return;
        try {
            messaging.convertAndSend(focusTopic(focus.meetingId()), focus);
        } catch (RuntimeException error) {
            log.warn("Không đẩy được số người mất tập trung của cuộc họp {}: {}", focus.meetingId(),
                    error.getClass().getSimpleName());
        }
    }

    public void pushTranscript(TranscriptSegmentMessage segment) {
        try {
            messaging.convertAndSend(transcriptTopic(segment.meetingId()), segment);
        } catch (RuntimeException error) {
            log.warn("Không đẩy được đoạn phiên âm {} của cuộc họp {}: {}", segment.segmentId(), segment.meetingId(),
                    error.getClass().getSimpleName());
        }
    }
}
