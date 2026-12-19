package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.UserRegistered;
import vn.meetmate.notification.service.UserEventsService;

/**
 * Nghe user.registered của auth-service (NEN-NOTI-01). Payload sai hợp đồng vào DLQ ngay, lỗi khác retry theo
 * KafkaConfig. Log chỉ ghi messageId, eventType, key (P13), không ghi email hay tên.
 */
@Component
public class UserEventsListener {
    private static final Logger log = LoggerFactory.getLogger(UserEventsListener.class);

    private final EventDecoder decoder;
    private final UserEventsService users;

    public UserEventsListener(EventDecoder decoder, UserEventsService users) {
        this.decoder = decoder;
        this.users = users;
    }

    @KafkaListener(id = "user-events", topics = KafkaTopics.USER_REGISTERED,
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        UserRegistered event = decoder.decode(record.value(), UserRegistered.class, record.topic(), record.key());
        users.registered(event);
        log.debug("Đã xử lý {} {} key {}", event.messageId(), event.eventType(), record.key());
    }
}
