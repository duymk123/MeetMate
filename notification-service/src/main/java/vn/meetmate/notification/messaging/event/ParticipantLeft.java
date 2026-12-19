package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** participant.left (docs/kafka/events.md), key meetingId. reason: LEFT, CONNECTION_TIMEOUT, REMOVED. */
public record ParticipantLeft(@NotNull UUID messageId,
                              @NotBlank String eventType,
                              @NotNull Instant occurredAt,
                              @NotNull UUID meetingId,
                              @NotNull UUID userId,
                              @NotBlank String reason,
                              @NotBlank String meetingStatus) implements BusinessEvent {
    public static final String REMOVED = "REMOVED";

    public boolean removed() {
        return REMOVED.equals(reason);
    }

    @Override
    public UUID key() {
        return meetingId;
    }
}
