package vn.meetmate.task.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;
import vn.meetmate.task.common.Priority;

import java.time.Instant;
import java.util.UUID;

/**
 * UpdateTaskRequest (UC-TASK-04). Trường vắng mặt giữ nguyên; description, assigneeId, dueAt gửi null là xóa
 * (assigneeId null là bỏ người phụ trách). title, priority không được null.
 */
@Getter
public class UpdateTaskRequest {

    @Size(min = 3, max = 200)
    private String title;
    @Size(max = 2000)
    private String description;
    private UUID assigneeId;
    private Instant dueAt;
    private Priority priority;

    @Setter
    @NotNull
    @PositiveOrZero
    private Long version;

    @JsonIgnore
    private boolean titleSet;
    @JsonIgnore
    private boolean descriptionSet;
    @JsonIgnore
    private boolean assigneeIdSet;
    @JsonIgnore
    private boolean dueAtSet;
    @JsonIgnore
    private boolean prioritySet;

    @JsonSetter("title")
    public void setTitle(String title) {
        this.title = title;
        this.titleSet = true;
    }

    @JsonSetter("description")
    public void setDescription(String description) {
        this.description = description;
        this.descriptionSet = true;
    }

    @JsonSetter("assigneeId")
    public void setAssigneeId(UUID assigneeId) {
        this.assigneeId = assigneeId;
        this.assigneeIdSet = true;
    }

    @JsonSetter("dueAt")
    public void setDueAt(Instant dueAt) {
        this.dueAt = dueAt;
        this.dueAtSet = true;
    }

    @JsonSetter("priority")
    public void setPriority(Priority priority) {
        this.priority = priority;
        this.prioritySet = true;
    }

    @JsonIgnore
    @AssertTrue(message = "must not be null or blank")
    public boolean isTitlePresentWhenSet() {
        return !titleSet || (title != null && !title.isBlank());
    }

    @JsonIgnore
    @AssertTrue(message = "must not be null")
    public boolean isPriorityPresentWhenSet() {
        return !prioritySet || priority != null;
    }
}
