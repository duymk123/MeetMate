package vn.meetmate.task.messaging;

import lombok.RequiredArgsConstructor;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.task.messaging.event.TeamMemberRemoved;
import vn.meetmate.task.service.TeamRemovalService;

@Component
@RequiredArgsConstructor
public class TeamEventsListener {
    private final EventDecoder decoder;
    private final TeamRemovalService removals;

    @KafkaListener(id = "task-team-removed", topics = KafkaTopics.TEAM_MEMBER_REMOVED,
            idIsGroup = false, autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        removals.unassign(decoder.decode(record.value(), TeamMemberRemoved.class, record.topic(), record.key()));
    }
}
