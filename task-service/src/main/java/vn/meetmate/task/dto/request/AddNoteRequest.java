package vn.meetmate.task.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Body POST /tasks/{taskId}/notes (UC-TASK-05 A3). */
public record AddNoteRequest(@NotBlank @Size(min = 1, max = 1000) String note) {
    @Override
    public String toString() {
        return "AddNoteRequest[length=" + (note == null ? 0 : note.length()) + "]";
    }
}
