package vn.meetmate.meeting.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.meeting.messaging.event.TeamMemberRemoved;
import vn.meetmate.meeting.service.TeamMembershipService;

/**
 * Nghe team.member-removed (NEN-MEET-01). Payload sai hợp đồng ném InvalidEventException, KafkaConfig đưa thẳng vào
 * meeting.dlq; lỗi khác retry 1, 2, 4 giây rồi vào DLQ. Log chỉ ghi messageId và key (P13).
 */
@Component
public class TeamEventsListener {
    private static final Logger log = LoggerFactory.getLogger(TeamEventsListener.class);

    private final EventDecoder decoder;
    private final TeamMembershipService membership;

    public TeamEventsListener(EventDecoder decoder, TeamMembershipService membership) {
        this.decoder = decoder;
        this.membership = membership;
    }

    @KafkaListener(id = "team-events", topics = KafkaTopics.TEAM_MEMBER_REMOVED,
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMemberRemoved(ConsumerRecord<String, String> record) {
        TeamMemberRemoved event = decoder.decode(record.value(), TeamMemberRemoved.class, record.topic(), record.key());
        int changed = membership.memberRemoved(event);
        log.debug("Đã xử lý {} key {}: {} cuộc họp", event.messageId(), record.key(), changed);
    }
}
