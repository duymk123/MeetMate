package vn.meetmate.notification.messaging.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

/** task.status-changed (docs/kafka/events.md), key taskId. reason là lý do mở lại hoặc hủy. */
public record TaskStatusChanged(@NotNull UUID messageId,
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
                                @NotNull Status fromStatus,
                                @NotNull Status toStatus,
                                @NotNull UUID changedBy,
                                @Size(max = 500) String reason) implements BusinessEvent {
    public enum Status { SUGGESTED, OPEN, IN_PROGRESS, DONE, REJECTED, CANCELLED }

    @Override
    public UUID key() {
        return taskId;
    }
}
