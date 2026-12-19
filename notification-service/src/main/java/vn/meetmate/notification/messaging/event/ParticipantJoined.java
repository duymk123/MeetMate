package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** participant.joined (docs/kafka/events.md), key meetingId. */
public record ParticipantJoined(@NotNull UUID messageId,
                                @NotBlank String eventType,
                                @NotNull Instant occurredAt,
                                @NotNull UUID meetingId,
                                @NotNull UUID userId,
                                @NotBlank String displayName,
                                @NotBlank String meetingStatus) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
