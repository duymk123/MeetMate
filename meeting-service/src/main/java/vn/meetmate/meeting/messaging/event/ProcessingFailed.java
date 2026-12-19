package vn.meetmate.meeting.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import vn.meetmate.meeting.common.ProcessingFailureReason;

import java.time.Instant;
import java.util.UUID;

/** processing.failed (docs/kafka/events.md), key meetingId. sequence cùng dãy với processing.progressed. */
public record ProcessingFailed(@NotNull UUID messageId,
                               @NotBlank String eventType,
                               @NotNull Instant occurredAt,
                               @NotNull UUID meetingId,
                               @NotNull UUID jobId,
                               @NotNull UUID hostId,
                               @NotNull Stage stage,
                               @NotNull ProcessingFailureReason reason,
                               @NotNull @PositiveOrZero Integer attempts,
                               @NotNull @Positive Integer sequence,
                               @NotNull Boolean retryable) implements BusinessEvent {
    public enum Stage { TRANSCRIBING, SUMMARIZING, EXTRACTING }

    @Override
    public UUID key() {
        return meetingId;
    }
}
