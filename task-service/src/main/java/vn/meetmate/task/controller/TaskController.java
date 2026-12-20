package vn.meetmate.task.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.service.TaskService;

/** Công việc của nhóm (docs/api/task-service-openapi.yaml, tag Tasks). */
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final TaskService taskService;

    public TaskController(TaskService taskService) {
        this.taskService = taskService;
    }

    /**
     * POST /api/v1/tasks
     * Mục đích: Tạo việc thủ công trạng thái OPEN (UC-TASK-03), kể cả việc AI bỏ sót của một cuộc họp (UC-TASK-02 A3).
     * Quyền: thành viên nhóm; có meetingId thì cuộc họp phải thuộc nhóm. Không là thành viên thì 404.
     * Header Idempotency-Key (UUID) tùy chọn: gửi lại cùng key cùng nội dung trả 200 với việc cũ; khác nội dung trả
     * 409 IDEMPOTENCY_KEY_REUSED. Tạo mới trả 201.
     * Lỗi: 400 VALIDATION_ERROR, ASSIGNEE_NOT_TEAM_MEMBER; 404 NOT_FOUND; 503 TEAM_SERVICE_UNAVAILABLE,
     * SERVICE_UNAVAILABLE (meeting-service).
     */
    @PostMapping
    public ResponseEntity<TaskDetailResponse> create(@AuthenticationPrincipal Actor actor,
                                                     @RequestHeader(value = "Idempotency-Key", required = false)
                                                     String idempotencyKey,
                                                     @Valid @RequestBody CreateTaskRequest request) {
        TaskService.CreateResult result = taskService.create(actor, request, idempotencyKey);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.task());
    }
}
