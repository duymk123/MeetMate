package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.UUID;

/** focus.warning-disputed (docs/kafka/events.md), key warningId. Lý do giải trình không đi qua Kafka. */
public record FocusWarningDisputed(@NotNull UUID messageId,
                                   @NotBlank String eventType,
                                   @NotNull Instant occurredAt,
                                   @NotNull UUID warningId,
                                   @NotNull UUID meetingId,
                                   @NotNull UUID hostId,
                                   @NotNull UUID userId,
                                   @NotBlank String displayName,
                                   @NotBlank String meetingTitle,
                                   @NotNull Instant reviewDeadline) implements BusinessEvent {
    @Override
    public UUID key() {
        return warningId;
    }
}
