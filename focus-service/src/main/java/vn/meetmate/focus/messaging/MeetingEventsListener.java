package vn.meetmate.focus.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.focus.messaging.event.MeetingEnded;
import vn.meetmate.focus.messaging.event.MeetingStarted;
import vn.meetmate.focus.messaging.event.ParticipantLeft;
import vn.meetmate.focus.service.MeetingEventService;

/**
 * Nghe meeting.started, participant.left, meeting.ended. Payload sai hợp đồng ném InvalidEventException, KafkaConfig
 * đưa thẳng vào focus.dlq; lỗi khác retry 1, 2, 4 giây rồi vào DLQ. Log chỉ ghi topic, offset và key (P13).
 */
@Component
public class MeetingEventsListener {
    private static final Logger log = LoggerFactory.getLogger(MeetingEventsListener.class);

    private final EventDecoder decoder;
    private final MeetingEventService meetings;

    public MeetingEventsListener(EventDecoder decoder, MeetingEventService meetings) {
        this.decoder = decoder;
        this.meetings = meetings;
    }

    /** idIsGroup = false: giữ group meetmate-focus của application.yml, không lấy id làm group. */
    @KafkaListener(id = "meeting-events", idIsGroup = false,
            topics = {KafkaTopics.MEETING_STARTED, KafkaTopics.PARTICIPANT_LEFT, KafkaTopics.MEETING_ENDED},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        boolean changed = switch (record.topic()) {
            case KafkaTopics.MEETING_STARTED -> meetings.meetingStarted(
                    decoder.decode(record.value(), MeetingStarted.class, record.topic(), record.key()));
            case KafkaTopics.PARTICIPANT_LEFT -> meetings.participantLeft(
                    decoder.decode(record.value(), ParticipantLeft.class, record.topic(), record.key()));
            case KafkaTopics.MEETING_ENDED -> meetings.meetingEnded(
                    decoder.decode(record.value(), MeetingEnded.class, record.topic(), record.key()));
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("{} offset {} key {}: {}", record.topic(), record.offset(), record.key(),
                changed ? "đã xử lý" : "bỏ qua");
    }
}
