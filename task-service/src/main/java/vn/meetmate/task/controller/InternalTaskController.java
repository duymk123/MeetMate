package vn.meetmate.task.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.task.dto.response.TaskSummaryResponse;
import vn.meetmate.task.service.TaskQueryService;

import java.util.List;
import java.util.UUID;

/** REST nội bộ của task-service (NEN-TASK-02). Chỉ token client_credentials của meeting-service (SecurityConfig). */
@RestController
@RequestMapping("/internal/tasks")
public class InternalTaskController {

    private final TaskQueryService queries;

    public InternalTaskController(TaskQueryService queries) {
        this.queries = queries;
    }

    /**
     * GET /internal/tasks?meetingId=
     * Mục đích: bảng công việc trong biên bản xuất (UC-SUM-06). Trả việc OPEN, IN_PROGRESS, DONE của cuộc họp,
     * theo thứ tự tạo; cuộc họp không có việc trả mảng rỗng. Lỗi: 400 VALIDATION_ERROR, 403 FORBIDDEN.
     */
    @GetMapping
    public List<TaskSummaryResponse> meetingTasks(@RequestParam UUID meetingId) {
        return queries.meetingTasks(meetingId);
    }
}
