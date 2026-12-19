package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.messaging.event.TeamMemberInvited;
import vn.meetmate.notification.messaging.event.TeamMemberJoined;
import vn.meetmate.notification.messaging.event.TeamMemberRemoved;
import vn.meetmate.notification.service.TeamNotificationService;

/**
 * Nghe ba topic của team-service. Payload sai hợp đồng ném InvalidEventException, KafkaConfig đưa thẳng vào DLQ;
 * lỗi khác retry 1, 2, 4 giây. Log chỉ ghi messageId, eventType, key (P13), không ghi email.
 */
@Component
public class TeamEventsListener {
    private static final Logger log = LoggerFactory.getLogger(TeamEventsListener.class);

    private final EventDecoder decoder;
    private final TeamNotificationService notifications;

    public TeamEventsListener(EventDecoder decoder, TeamNotificationService notifications) {
        this.decoder = decoder;
        this.notifications = notifications;
    }

    @KafkaListener(id = "team-events",
            topics = {KafkaTopics.TEAM_MEMBER_INVITED, KafkaTopics.TEAM_MEMBER_JOINED, KafkaTopics.TEAM_MEMBER_REMOVED},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        BusinessEvent event = switch (record.topic()) {
            case KafkaTopics.TEAM_MEMBER_INVITED -> {
                var invited = decoder.decode(record.value(), TeamMemberInvited.class, record.topic(), record.key());
                notifications.invited(invited);
                yield invited;
            }
            case KafkaTopics.TEAM_MEMBER_JOINED -> {
                var joined = decoder.decode(record.value(), TeamMemberJoined.class, record.topic(), record.key());
                notifications.joined(joined);
                yield joined;
            }
            case KafkaTopics.TEAM_MEMBER_REMOVED -> {
                var removed = decoder.decode(record.value(), TeamMemberRemoved.class, record.topic(), record.key());
                notifications.removed(removed);
                yield removed;
            }
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("Đã xử lý {} {} key {}", event.messageId(), event.eventType(), record.key());
    }
}
