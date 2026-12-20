package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.messaging.event.MinutesPublished;
import vn.meetmate.notification.messaging.event.ProcessingFailed;
import vn.meetmate.notification.messaging.event.ProcessingProgressed;
import vn.meetmate.notification.messaging.event.SummaryGenerated;
import vn.meetmate.notification.service.MinutesNotificationService;

/**
 * Nghe xử lý sau họp và biên bản (MINH-22). Payload sai hợp đồng ném InvalidEventException, KafkaConfig đưa thẳng vào
 * notification.dlq; lỗi khác retry 1, 2, 4 giây rồi vào DLQ. Log chỉ ghi messageId và key, không ghi biên bản (P13).
 */
@Component
public class MinutesEventsListener {
    private static final Logger log = LoggerFactory.getLogger(MinutesEventsListener.class);

    private final EventDecoder decoder;
    private final MinutesNotificationService minutes;

    public MinutesEventsListener(EventDecoder decoder, MinutesNotificationService minutes) {
        this.decoder = decoder;
        this.minutes = minutes;
    }

    @KafkaListener(id = "minutes-events",
            topics = {KafkaTopics.PROCESSING_PROGRESSED, KafkaTopics.SUMMARY_GENERATED, KafkaTopics.PROCESSING_FAILED,
                    KafkaTopics.MINUTES_PUBLISHED},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        BusinessEvent event = switch (record.topic()) {
            case KafkaTopics.PROCESSING_PROGRESSED -> {
                var progressed = decode(record, ProcessingProgressed.class);
                minutes.progressed(progressed);
                yield progressed;
            }
            case KafkaTopics.SUMMARY_GENERATED -> {
                var generated = decode(record, SummaryGenerated.class);
                minutes.summaryGenerated(generated);
                yield generated;
            }
            case KafkaTopics.PROCESSING_FAILED -> {
                var failed = decode(record, ProcessingFailed.class);
                minutes.processingFailed(failed);
                yield failed;
            }
            case KafkaTopics.MINUTES_PUBLISHED -> {
                var published = decode(record, MinutesPublished.class);
                minutes.published(published);
                yield published;
            }
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("Đã xử lý {} {} key {}", event.messageId(), event.eventType(), record.key());
    }

    private <T extends BusinessEvent> T decode(ConsumerRecord<String, String> record, Class<T> type) {
        return decoder.decode(record.value(), type, record.topic(), record.key());
    }
}
