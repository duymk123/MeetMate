package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.TranscriptSegmentFinalized;
import vn.meetmate.notification.realtime.RealtimePusher;
import vn.meetmate.notification.realtime.TranscriptSegmentMessage;

/**
 * MINH-19 (UC-TRANS-01 bước 8): đẩy nguyên đoạn đã chốt lên /topic/meetings/{id}/transcript, không lưu (events.md).
 * Không claim processed_events vì topic có lưu lượng cao nhất; message gửi lặp thì desktop bỏ đoạn trùng theo segmentId.
 * Payload sai hợp đồng vào DLQ ngay. Log chỉ ghi topic, offset, key, không ghi văn bản (P13, BR-TRANS-05).
 */
@Component
public class TranscriptEventsListener {
    private static final Logger log = LoggerFactory.getLogger(TranscriptEventsListener.class);

    private final EventDecoder decoder;
    private final RealtimePusher pusher;

    public TranscriptEventsListener(EventDecoder decoder, RealtimePusher pusher) {
        this.decoder = decoder;
        this.pusher = pusher;
    }

    @KafkaListener(id = "transcript-events", topics = KafkaTopics.TRANSCRIPT_SEGMENT_FINALIZED,
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        var segment = decoder.decode(record.value(), TranscriptSegmentFinalized.class, record.topic(), record.key());
        pusher.pushTranscript(TranscriptSegmentMessage.from(segment));
        log.debug("Đã đẩy {} offset {} key {}", record.topic(), record.offset(), record.key());
    }
}
