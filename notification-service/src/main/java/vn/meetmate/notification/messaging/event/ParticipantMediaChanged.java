package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** participant.media-changed (docs/kafka/events.md), key meetingId. */
public record ParticipantMediaChanged(@NotNull UUID messageId,
                                      @NotBlank String eventType,
                                      @NotNull Instant occurredAt,
                                      @NotNull UUID meetingId,
                                      @NotNull UUID userId,
                                      @NotNull Boolean micOn,
                                      @NotNull Boolean cameraOn,
                                      @NotBlank String meetingStatus) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
