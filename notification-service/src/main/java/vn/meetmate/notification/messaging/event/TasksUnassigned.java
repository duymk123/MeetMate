package vn.meetmate.notification.messaging.event;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** tasks.unassigned (docs/kafka/events.md), key teamId. tasks rỗng khi người rời nhóm không phụ trách việc nào. */
public record TasksUnassigned(@NotNull UUID messageId,
                              @NotBlank String eventType,
                              @NotNull Instant occurredAt,
                              @NotNull UUID teamId,
                              @NotNull UUID userId,
                              @NotNull UUID ownerId,
                              @NotNull UUID sourceMessageId,
                              @NotNull List<@NotNull @Valid Item> tasks) implements BusinessEvent {
    public record Item(@NotNull UUID taskId, @NotBlank String title, Instant dueAt) {}

    @Override
    public UUID key() {
        return teamId;
    }
}
