package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.time.Instant;
import java.util.UUID;

/** task.assigned (docs/kafka/events.md), key taskId. Có các trường dùng chung của task-service. */
public record TaskAssigned(@NotNull UUID messageId,
                           @NotBlank String eventType,
                           @NotNull Instant occurredAt,
                           @NotNull UUID taskId,
                           @NotNull @PositiveOrZero Long taskVersion,
                           @NotNull UUID teamId,
                           @NotBlank String title,
                           Instant dueAt,
                           UUID meetingId,
                           UUID meetingHostId,
                           UUID createdBy,
                           UUID assigneeId,
                           UUID previousAssigneeId,
                           UUID assignedBy,
                           @NotNull Reason reason) implements BusinessEvent {
    public enum Reason { REVIEW_ACCEPTED, CREATED, REASSIGNED, MEMBER_REMOVED }

    @Override
    public UUID key() {
        return taskId;
    }
}
