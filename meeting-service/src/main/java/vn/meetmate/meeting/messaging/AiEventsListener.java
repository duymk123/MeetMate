package vn.meetmate.meeting.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.meeting.messaging.event.ProcessingFailed;
import vn.meetmate.meeting.messaging.event.ProcessingProgressed;
import vn.meetmate.meeting.messaging.event.SummaryGenerated;
import vn.meetmate.meeting.service.AiResultService;

/**
 * Nghe processing.progressed, summary.generated, processing.failed của ai-service (DUY-14, UC-SUM-01). Payload sai
 * hợp đồng ném InvalidEventException, KafkaConfig đưa thẳng vào meeting.dlq; lỗi khác retry 1, 2, 4 giây rồi vào
 * DLQ. Log chỉ ghi topic, offset và key, không ghi nội dung biên bản (P13).
 */
@Component
public class AiEventsListener {
    private static final Logger log = LoggerFactory.getLogger(AiEventsListener.class);

    private final EventDecoder decoder;
    private final AiResultService results;

    public AiEventsListener(EventDecoder decoder, AiResultService results) {
        this.decoder = decoder;
        this.results = results;
    }

    @KafkaListener(id = "ai-events",
            topics = {KafkaTopics.PROCESSING_PROGRESSED, KafkaTopics.SUMMARY_GENERATED, KafkaTopics.PROCESSING_FAILED},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        boolean changed = switch (record.topic()) {
            case KafkaTopics.PROCESSING_PROGRESSED -> results.progressed(
                    decoder.decode(record.value(), ProcessingProgressed.class, record.topic(), record.key()));
            case KafkaTopics.SUMMARY_GENERATED -> results.summaryGenerated(
                    decoder.decode(record.value(), SummaryGenerated.class, record.topic(), record.key()));
            case KafkaTopics.PROCESSING_FAILED -> results.failed(
                    decoder.decode(record.value(), ProcessingFailed.class, record.topic(), record.key()));
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("{} offset {} key {}: {}", record.topic(), record.offset(), record.key(),
                changed ? "đã xử lý" : "bỏ qua");
    }
}
