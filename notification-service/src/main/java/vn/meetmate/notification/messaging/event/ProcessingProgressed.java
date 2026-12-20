package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/** processing.progressed (docs/kafka/events.md), key meetingId. FAILED không đi qua topic này. */
public record ProcessingProgressed(@NotNull UUID messageId,
                                   @NotBlank String eventType,
                                   @NotNull Instant occurredAt,
                                   @NotNull UUID meetingId,
                                   @NotNull UUID jobId,
                                   @NotNull Status status,
                                   @NotNull @PositiveOrZero Long sequence,
                                   @NotNull @PositiveOrZero Integer reprocessCount) implements BusinessEvent {
    public enum Status { PENDING, TRANSCRIBING, SUMMARIZING, EXTRACTING, COMPLETED }

    @Override
    public UUID key() {
        return meetingId;
    }
}
