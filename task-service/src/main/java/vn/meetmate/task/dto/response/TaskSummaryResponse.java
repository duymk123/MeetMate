package vn.meetmate.task.dto.response;

import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;

import java.time.Instant;
import java.util.UUID;

/** TaskSummary: một dòng của danh sách việc và thẻ Kanban (SCR-15). */
public record TaskSummaryResponse(UUID taskId,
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
                                  long version) {
}
