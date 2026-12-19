package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.UUID;

/**
 * meeting.started (docs/kafka/events.md), key meetingId. Ở đây chỉ dùng để hủy lời nhắc họp; thông báo
 * MEETING_STARTED thuộc MINH-18 nên chưa khai báo participants.
 */
public record MeetingStarted(@NotNull UUID messageId,
                             @NotBlank String eventType,
                             @NotNull Instant occurredAt,
                             @NotNull UUID meetingId,
                             @NotNull @Positive Long meetingVersion,
                             @NotNull UUID teamId,
                             @NotNull Instant startedAt) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
