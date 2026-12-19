package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.time.Instant;
import java.util.UUID;

/** meeting.ended (docs/kafka/events.md), key meetingId. Ở đây chỉ cần để đẩy trạng thái ENDED (MINH-18). */
public record MeetingEnded(@NotNull UUID messageId,
                           @NotBlank String eventType,
                           @NotNull Instant occurredAt,
                           @NotNull UUID meetingId,
                           @NotNull @Positive Long meetingVersion,
                           @NotNull UUID teamId,
                           @NotNull Instant endedAt,
                           @NotBlank String endReason) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
