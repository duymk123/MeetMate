package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/** meeting.paused và meeting.resumed (docs/kafka/events.md) cùng hình, key meetingId. */
public record MeetingPauseChanged(@NotNull UUID messageId,
                                  @NotBlank String eventType,
                                  @NotNull Instant occurredAt,
                                  @NotNull UUID meetingId,
                                  @NotNull @Positive Long meetingVersion,
                                  @NotNull @PositiveOrZero Long offsetMs,
                                  @NotNull UUID changedBy) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
