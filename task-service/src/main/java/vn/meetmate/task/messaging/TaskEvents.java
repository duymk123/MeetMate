package vn.meetmate.task.messaging;

import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Payload các topic task.* (docs/kafka/events.md, mục task-service). Gọi sau flush để taskVersion là version mới. */
public final class TaskEvents {

    /** reason của task.assigned. */
    public enum AssignReason {
        REVIEW_ACCEPTED,
        CREATED,
        REASSIGNED,
        MEMBER_REMOVED
    }

    private TaskEvents() {
    }

    public static Map<String, Object> assigned(Task task, UUID previousAssigneeId, UUID assignedBy,
                                               AssignReason reason) {
        Map<String, Object> fields = common(task);
        fields.put("assigneeId", task.getAssigneeId());
        fields.put("previousAssigneeId", previousAssigneeId);
        fields.put("assignedBy", assignedBy);
        fields.put("reason", reason.name());
        return fields;
    }

    public static Map<String, Object> statusChanged(Task task, TaskStatus from, UUID changedBy, String reason) {
        Map<String, Object> fields = common(task);
        fields.put("assigneeId", task.getAssigneeId());
        fields.put("fromStatus", from.name());
        fields.put("toStatus", task.getStatus().name());
        fields.put("changedBy", changedBy);
        fields.put("reason", reason);
        return fields;
    }

    /** task.due-soon, task.overdue (UC-TASK-07): dueAt luôn có, timezone là múi giờ nhóm để hiện hạn trong email. */
    public static Map<String, Object> dueReminder(Task task, String timezone) {
        Map<String, Object> fields = common(task);
        fields.put("assigneeId", task.getAssigneeId());
        fields.put("timezone", timezone);
        return fields;
    }

    /** Trường dùng chung để notification-service chọn người nhận. */
    private static Map<String, Object> common(Task task) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("taskId", task.getId());
        fields.put("taskVersion", task.getVersion());
        fields.put("teamId", task.getTeamId());
        fields.put("title", task.getTitle());
        fields.put("dueAt", task.getDueAt());
        fields.put("meetingId", task.getMeetingId());
        fields.put("meetingHostId", task.getMeetingHostId());
        fields.put("createdBy", task.getCreatedBy());
        return fields;
    }
}
