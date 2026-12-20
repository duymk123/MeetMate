package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/** processing.failed (docs/kafka/events.md), key meetingId. */
public record ProcessingFailed(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull UUID jobId,
                               @NotNull UUID hostId,
                               @NotNull Stage stage,
                               @NotNull Reason reason,
                               @NotNull @PositiveOrZero Integer attempts,
                               @NotNull @PositiveOrZero Long sequence,
                               @NotNull Boolean retryable) implements BusinessEvent {
    public enum Stage { TRANSCRIBING, SUMMARIZING, EXTRACTING }

    public enum Reason {
        INSUFFICIENT_CONTENT, LLM_UNAVAILABLE, LLM_MODE_UNAVAILABLE, TRANSCRIPTION_FAILED, EXTRACTION_FAILED
    }

    @Override
    public UUID key() {
        return meetingId;
    }
}
