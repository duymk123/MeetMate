package vn.meetmate.task.dto.response;

import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;

import java.time.Instant;
import java.util.UUID;

/** TaskDetail (TaskSummary cộng mô tả, người tạo, nguồn, quyền). */
public record TaskDetailResponse(UUID taskId,
                                 UUID teamId,
                                 String teamName,
                                 String title,
                                 TaskStatus status,
                                 Priority priority,
                                 PersonRef assignee,
                                 Instant dueAt,
                                 boolean overdue,
                                 UUID meetingId,
                                 String meetingTitle,
                                 boolean aiExtracted,
                                 Instant updatedAt,
                                 long version,
                                 String description,
                                 PersonRef createdBy,
                                 Instant createdAt,
                                 TaskSourceResponse source,
                                 TaskPermissions permissions) {
}
