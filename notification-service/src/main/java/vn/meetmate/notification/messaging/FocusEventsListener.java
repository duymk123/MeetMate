package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.messaging.event.FocusDisputeResolved;
import vn.meetmate.notification.messaging.event.FocusLiveStatus;
import vn.meetmate.notification.messaging.event.FocusReportReady;
import vn.meetmate.notification.messaging.event.FocusWarningDisputed;
import vn.meetmate.notification.service.FocusNotificationService;

/**
 * Nghe sự kiện giám sát tập trung (MINH-26). Payload sai hợp đồng ném InvalidEventException, KafkaConfig đưa thẳng vào
 * notification.dlq; lỗi khác retry 1, 2, 4 giây rồi vào DLQ. Log chỉ ghi messageId và key (P13).
 */
@Component
public class FocusEventsListener {
    private static final Logger log = LoggerFactory.getLogger(FocusEventsListener.class);

    private final EventDecoder decoder;
    private final FocusNotificationService focus;

    public FocusEventsListener(EventDecoder decoder, FocusNotificationService focus) {
        this.decoder = decoder;
        this.focus = focus;
    }

    @KafkaListener(id = "focus-events",
            topics = {KafkaTopics.FOCUS_LIVE_STATUS, KafkaTopics.FOCUS_REPORT_READY, KafkaTopics.FOCUS_WARNING_DISPUTED,
                    KafkaTopics.FOCUS_DISPUTE_RESOLVED},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        BusinessEvent event = switch (record.topic()) {
            case KafkaTopics.FOCUS_LIVE_STATUS -> {
                var live = decode(record, FocusLiveStatus.class);
                focus.liveStatus(live);
                yield live;
            }
            case KafkaTopics.FOCUS_REPORT_READY -> {
                var report = decode(record, FocusReportReady.class);
                focus.reportReady(report);
                yield report;
            }
            case KafkaTopics.FOCUS_WARNING_DISPUTED -> {
                var disputed = decode(record, FocusWarningDisputed.class);
                focus.warningDisputed(disputed);
                yield disputed;
            }
            case KafkaTopics.FOCUS_DISPUTE_RESOLVED -> {
                var resolved = decode(record, FocusDisputeResolved.class);
                focus.disputeResolved(resolved);
                yield resolved;
            }
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("Đã xử lý {} {} key {}", event.messageId(), event.eventType(), record.key());
    }

    private <T extends BusinessEvent> T decode(ConsumerRecord<String, String> record, Class<T> type) {
        return decoder.decode(record.value(), type, record.topic(), record.key());
    }
}
