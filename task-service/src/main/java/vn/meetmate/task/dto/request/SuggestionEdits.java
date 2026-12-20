package vn.meetmate.task.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import vn.meetmate.task.common.Priority;

import java.time.Instant;
import java.util.UUID;

/**
 * edits của một quyết định ACCEPT. Trường vắng mặt giữ nguyên giá trị AI gợi ý; description, assigneeId, dueAt gửi
 * null là xóa. title, priority không được null.
 */
@Getter
public class SuggestionEdits {

    @Size(min = 3, max = 200)
    private String title;
    @Size(max = 2000)
    private String description;
    private UUID assigneeId;
    private Instant dueAt;
    private Priority priority;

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
