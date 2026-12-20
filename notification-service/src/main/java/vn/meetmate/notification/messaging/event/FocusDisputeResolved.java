package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** focus.dispute-resolved (docs/kafka/events.md), key warningId. Phản hồi của chủ trì không đi qua Kafka. */
public record FocusDisputeResolved(@NotNull UUID messageId,
                                   @NotBlank String eventType,
                                   @NotNull Instant occurredAt,
                                   @NotNull UUID warningId,
                                   @NotNull UUID meetingId,
                                   @NotNull UUID userId,
                                   @NotBlank String meetingTitle,
                                   @NotNull Decision decision,
                                   @NotNull UUID resolvedBy) implements BusinessEvent {
    public enum Decision { UPHELD, DISMISSED }

    @Override
    public UUID key() {
        return warningId;
    }
}
