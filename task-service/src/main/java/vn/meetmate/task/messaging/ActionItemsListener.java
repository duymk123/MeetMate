package vn.meetmate.task.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.task.messaging.event.ActionItemsExtracted;
import vn.meetmate.task.service.SuggestionImportService;

/**
 * Nghe actionitems.extracted của ai-service (UC-TASK-01 bước 5, UC-SUM-04 A1). Payload sai vào task.dlq ngay;
 * team-service lỗi thì retry 1, 2, 4 giây rồi vào DLQ (UC-TASK-01 E2).
 */
@Component
public class ActionItemsListener {
    private static final Logger log = LoggerFactory.getLogger(ActionItemsListener.class);

    private final EventDecoder decoder;
    private final SuggestionImportService imports;

    public ActionItemsListener(EventDecoder decoder, SuggestionImportService imports) {
        this.decoder = decoder;
        this.imports = imports;
    }

    @KafkaListener(id = "actionitems-extracted", topics = KafkaTopics.ACTIONITEMS_EXTRACTED,
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        ActionItemsExtracted event = decoder.decode(record.value(), ActionItemsExtracted.class, record.topic(),
                record.key());
        boolean processed = imports.importSuggestions(event);
        log.debug("{} offset {} key {}: {}", record.topic(), record.offset(), record.key(),
                processed ? "đã xử lý" : "bỏ qua");
    }
}
