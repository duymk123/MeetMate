package vn.meetmate.task.repository;

import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.entity.Task;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Điều kiện lọc của GET /tasks và /tasks/me (UC-TASK-06 A2). Trường null là không lọc.
 *
 * @param unassigned true thì chỉ lấy việc chưa có người phụ trách
 * @param now        mốc tính quá hạn và "trong 7 ngày tới"
 */
public record TaskSearch(UUID teamId,
                         UUID assigneeId,
                         boolean unassigned,
                         UUID meetingId,
                         Set<TaskStatus> statuses,
                         Due due,
                         Priority priority,
                         String query,
                         Instant now,
                         List<Order> orders,
                         int page,
                         int size) {

    /** DueFilter. */
    public enum Due {
        OVERDUE,
        NEXT_7_DAYS,
        NONE
    }

    /** Trường sort cho phép theo OpenAPI. */
    public enum SortField {
        DUE_AT("dueAt"),
        CREATED_AT("createdAt"),
        PRIORITY("priority"),
        UPDATED_AT("updatedAt");

        private final String param;

        SortField(String param) {
            this.param = param;
        }

        public String param() {
            return param;
        }
    }

    public record Order(SortField field, boolean ascending) {
    }

    /** Kết quả một trang. */
    public record Result(List<Task> content, long totalElements) {
    }
}
