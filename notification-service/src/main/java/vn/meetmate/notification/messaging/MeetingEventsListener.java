package vn.meetmate.notification.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.messaging.event.BusinessEvent;
import vn.meetmate.notification.messaging.event.MeetingCancelled;
import vn.meetmate.notification.messaging.event.MeetingScheduled;
import vn.meetmate.notification.messaging.event.MeetingStarted;
import vn.meetmate.notification.messaging.event.MeetingUpdated;
import vn.meetmate.notification.service.MeetingNotificationService;

/**
 * Nghe vòng đời cuộc họp của meeting-service (MINH-17; meeting.started chỉ để hủy lời nhắc). Cùng key meetingId nên
 * các message của một cuộc họp đến theo thứ tự. Payload sai hợp đồng vào DLQ ngay; log không ghi tiêu đề cuộc họp.
 */
@Component
public class MeetingEventsListener {
    private static final Logger log = LoggerFactory.getLogger(MeetingEventsListener.class);

    private final EventDecoder decoder;
    private final MeetingNotificationService meetings;

    public MeetingEventsListener(EventDecoder decoder, MeetingNotificationService meetings) {
        this.decoder = decoder;
        this.meetings = meetings;
    }

    @KafkaListener(id = "meeting-events",
            topics = {KafkaTopics.MEETING_SCHEDULED, KafkaTopics.MEETING_UPDATED, KafkaTopics.MEETING_CANCELLED,
                    KafkaTopics.MEETING_STARTED},
            autoStartup = "${meetmate.kafka.listener-auto-startup:true}")
    public void onMessage(ConsumerRecord<String, String> record) {
        BusinessEvent event = switch (record.topic()) {
            case KafkaTopics.MEETING_SCHEDULED -> {
                var scheduled = decoder.decode(record.value(), MeetingScheduled.class, record.topic(), record.key());
                meetings.scheduled(scheduled);
                yield scheduled;
            }
            case KafkaTopics.MEETING_UPDATED -> {
                var updated = decoder.decode(record.value(), MeetingUpdated.class, record.topic(), record.key());
                meetings.updated(updated);
                yield updated;
            }
            case KafkaTopics.MEETING_CANCELLED -> {
                var cancelled = decoder.decode(record.value(), MeetingCancelled.class, record.topic(), record.key());
                meetings.cancelled(cancelled);
                yield cancelled;
            }
            case KafkaTopics.MEETING_STARTED -> {
                var started = decoder.decode(record.value(), MeetingStarted.class, record.topic(), record.key());
                meetings.started(started);
                yield started;
            }
            default -> throw new InvalidEventException("Unexpected topic");
        };
        log.debug("Đã xử lý {} {} key {}", event.messageId(), event.eventType(), record.key());
    }
}
