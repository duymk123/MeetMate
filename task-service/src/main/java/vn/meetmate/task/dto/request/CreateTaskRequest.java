package vn.meetmate.task.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import vn.meetmate.task.common.Priority;

import java.time.Instant;
import java.util.UUID;

/** CreateTaskRequest (UC-TASK-03). priority bỏ trống là MEDIUM. */
public record CreateTaskRequest(@NotNull UUID teamId,
                                UUID meetingId,
                                @NotBlank @Size(min = 3, max = 200) String title,
                                @Size(max = 2000) String description,
                                UUID assigneeId,
                                Instant dueAt,
                                Priority priority) {
    public Priority priorityOrDefault() {
        return priority == null ? Priority.MEDIUM : priority;
    }
}
