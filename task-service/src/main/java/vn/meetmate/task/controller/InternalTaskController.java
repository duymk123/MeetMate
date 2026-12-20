package vn.meetmate.task.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.task.common.ServiceCaller;
import vn.meetmate.task.service.TaskQueryService;

import java.util.List;
import java.util.UUID;

/** REST nội bộ của task-service (NEN-TASK-02). Chọn dữ liệu theo client_credentials đã xác minh. */
@RestController
@RequestMapping("/internal/tasks")
public class InternalTaskController {

    private final TaskQueryService queries;

    public InternalTaskController(TaskQueryService queries) {
        this.queries = queries;
    }

    /**
     * GET /internal/tasks?meetingId=
     * UC-SUM-06 dùng bảng việc trong biên bản xuất. UC-SUM-04 A1 chỉ cần tiêu đề và trạng thái
     * để tránh gợi ý trùng. Không cho client chọn kiểu dữ liệu bằng tham số.
     */
    @GetMapping
    public List<?> meetingTasks(@RequestParam UUID meetingId, @AuthenticationPrincipal ServiceCaller caller) {
        return "meetmate-ai-service".equals(caller.clientId())
                ? queries.extractionTasks(meetingId)
                : queries.meetingTasks(meetingId);
    }
}
