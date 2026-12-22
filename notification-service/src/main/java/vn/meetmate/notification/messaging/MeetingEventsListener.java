package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.messaging.event.MeetingCancelled;
import vn.meetmate.notification.messaging.event.MeetingEnded;
import vn.meetmate.notification.messaging.event.MeetingPauseChanged;
import vn.meetmate.notification.messaging.event.MeetingScheduled;
import vn.meetmate.notification.messaging.event.MeetingStarted;
import vn.meetmate.notification.messaging.event.MeetingUpdated;
import vn.meetmate.notification.messaging.event.ParticipantJoined;
import vn.meetmate.notification.messaging.event.ParticipantLeft;
import vn.meetmate.notification.messaging.event.ParticipantMediaChanged;
import vn.meetmate.notification.service.MeetingNotificationService;
import vn.meetmate.notification.service.MeetingStateService;

/**
 * Nghe vòng đời cuộc họp của meeting-service: thông báo, email, lời nhắc (MINH-17) và trạng thái trên
 * /topic/meetings/{id}/state (MINH-18). Cùng key meetingId nên message của một cuộc họp trong một topic đến theo thứ
 * tự; giữa các topic có thể đảo. Payload sai hợp đồng vào DLQ ngay; log không ghi tiêu đề cuộc họp.
 */
@Component
public class MeetingEventsListener {
    private static final Logger log = LoggerFactory.getLogger(MeetingEventsListener.class);

    private final EventDecoder decoder;
    private final MeetingNotificationService meetings;
    private final MeetingStateService states;

    public MeetingEventsListener(EventDecoder decoder, MeetingNotificationService meetings,
                                 MeetingStateService states) {
        this.decoder = decoder;
        this.meetings = meetings;
        this.states = states;
    }

    @KafkaListener(id = "meeting-events",
            topics = {KafkaTopics.MEETING_SCHEDULED, KafkaTopics.MEETING_UPDATED, KafkaTopics.MEETING_CANCELLED,
                    KafkaTopics.MEETING_STARTED, KafkaTopics.MEETING_PAUSED, KafkaTopics.MEETING_RESUMED,
                    KafkaTopics.MEETING_ENDED, KafkaTopics.PARTICIPANT_JOINED, KafkaTopics.PARTICIPANT_LEFT,
                    KafkaTopics.PARTICIPANT_MEDIA_CHANGED},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        BusinessEvent event = switch (record.topic()) {
            case KafkaTopics.MEETING_SCHEDULED -> {
                var scheduled = decode(record, MeetingScheduled.class);
                meetings.scheduled(scheduled);
                yield scheduled;
            }
            case KafkaTopics.MEETING_UPDATED -> {
                var updated = decode(record, MeetingUpdated.class);
                meetings.updated(updated);
                yield updated;
            }
            case KafkaTopics.MEETING_CANCELLED -> {
                var cancelled = decode(record, MeetingCancelled.class);
                meetings.cancelled(cancelled);
                yield cancelled;
            }
            case KafkaTopics.MEETING_STARTED -> {
                var started = decode(record, MeetingStarted.class);
                meetings.started(started);
                yield started;
            }
            case KafkaTopics.MEETING_PAUSED -> {
                var paused = decode(record, MeetingPauseChanged.class);
                states.paused(paused);
                yield paused;
            }
            case KafkaTopics.MEETING_RESUMED -> {
                var resumed = decode(record, MeetingPauseChanged.class);
                states.resumed(resumed);
                yield resumed;
            }
            case KafkaTopics.MEETING_ENDED -> {
                var ended = decode(record, MeetingEnded.class);
                states.ended(ended);
                yield ended;
            }
            case KafkaTopics.PARTICIPANT_JOINED -> {
                var joined = decode(record, ParticipantJoined.class);
                states.participantJoined(joined);
                yield joined;
            }
            case KafkaTopics.PARTICIPANT_LEFT -> {
                var left = decode(record, ParticipantLeft.class);
                states.participantLeft(left);
                yield left;
            }
            case KafkaTopics.PARTICIPANT_MEDIA_CHANGED -> {
                var media = decode(record, ParticipantMediaChanged.class);
                states.participantMediaChanged(media);
                yield media;
            }
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("Đã xử lý {} {} key {}", event.messageId(), event.eventType(), record.key());
    }

    private <T extends BusinessEvent> T decode(ConsumerRecord<String, String> record, Class<T> type) {
        return decoder.decode(record.value(), type, record.topic(), record.key());
    }
}
