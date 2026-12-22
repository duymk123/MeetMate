package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/**
 * task.due-soon và task.overdue (docs/kafka/events.md), key taskId. Hai topic cùng payload: các trường dùng chung của
 * task-service, dueAt luôn có, kèm assigneeId và timezone của nhóm.
 */
public record TaskDue(@NotNull UUID messageId,
                      @NotBlank String eventType,
                      @NotNull Instant occurredAt,
                      @NotNull UUID taskId,
                      @NotNull @PositiveOrZero Long taskVersion,
                      @NotNull UUID teamId,
                      @NotBlank String title,
                      @NotNull Instant dueAt,
                      UUID meetingId,
                      UUID meetingHostId,
                      UUID createdBy,
                      @NotNull UUID assigneeId,
                      @NotBlank String timezone) implements BusinessEvent {

    @Override
    public UUID key() {
        return taskId;
    }
}
