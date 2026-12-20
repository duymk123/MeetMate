package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/** tasks.suggested (docs/kafka/events.md), key meetingId. */
public record TasksSuggested(@NotNull UUID messageId,
                             @NotBlank String eventType,
                             @NotNull Instant occurredAt,
                             @NotNull UUID meetingId,
                             @NotNull UUID teamId,
                             @NotNull UUID hostId,
                             @NotBlank String meetingTitle,
                             @NotNull @Positive Integer generation,
                             @NotNull @PositiveOrZero Integer suggestedCount,
                             @NotNull @PositiveOrZero Integer replacedCount) implements BusinessEvent {
    @Override
    public UUID key() {
        return meetingId;
    }
}
