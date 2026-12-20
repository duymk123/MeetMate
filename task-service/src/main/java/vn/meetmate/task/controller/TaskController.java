package vn.meetmate.task.controller;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.request.AddNoteRequest;
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.dto.request.TransitionRequest;
import vn.meetmate.task.dto.request.UpdateTaskRequest;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskHistoryResponse;
import vn.meetmate.task.dto.response.TaskPageResponse;
import vn.meetmate.task.repository.TaskSearch;
import vn.meetmate.task.service.TaskQueryService;
import vn.meetmate.task.service.TaskService;
import vn.meetmate.task.service.TaskService.Transition;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** Công việc của nhóm (docs/api/task-service-openapi.yaml, tag Tasks và Status). */
@RestController
@RequestMapping("/api/v1/tasks")
public class TaskController {

    private final TaskService taskService;
    private final TaskQueryService queries;

    public TaskController(TaskService taskService, TaskQueryService queries) {
        this.taskService = taskService;
        this.queries = queries;
    }

    /**
     * GET /api/v1/tasks?teamId=&status=&assigneeId=&unassigned=&meetingId=&due=&priority=&q=&page=&size=&sort=
     * Mục đích: "Việc của nhóm" dạng danh sách hoặc Kanban (UC-TASK-06 A1, A2). Quyền: thành viên nhóm; không trả
     * việc SUGGESTED, REJECTED (BR-TASK-05). sort: dueAt, createdAt, priority, updatedAt; mặc định theo hạn tăng dần.
     * Lỗi: 400 VALIDATION_ERROR, 404 NOT_FOUND, 503 TEAM_SERVICE_UNAVAILABLE.
     */
    @GetMapping
    public TaskPageResponse listTeam(@AuthenticationPrincipal Actor actor,
                                     @RequestParam UUID teamId,
                                     @RequestParam(required = false) List<TaskStatus> status,
                                     @RequestParam(required = false) UUID assigneeId,
                                     @RequestParam(defaultValue = "false") boolean unassigned,
                                     @RequestParam(required = false) UUID meetingId,
                                     @RequestParam(required = false) TaskSearch.Due due,
                                     @RequestParam(required = false) Priority priority,
                                     @RequestParam(required = false) @Size(max = 100) String q,
                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size,
                                     HttpServletRequest request) {
        TaskQueryService.TeamFilter filter = new TaskQueryService.TeamFilter(teamId, status, assigneeId, unassigned,
                meetingId, due, priority, q);
        return queries.listTeam(actor, filter, sortParams(request), page, size);
    }

    /**
     * GET /api/v1/tasks/me?status=&teamId=&due=&page=&size=
     * Mục đích: "Việc của tôi" trên mọi nhóm (UC-TASK-06 bước 1). Mặc định OPEN, IN_PROGRESS, sắp theo hạn tăng dần,
     * việc không có hạn xếp cuối. Lỗi: 400 VALIDATION_ERROR.
     */
    @GetMapping("/me")
    public TaskPageResponse listMine(@AuthenticationPrincipal Actor actor,
                                     @RequestParam(required = false) List<TaskStatus> status,
                                     @RequestParam(required = false) UUID teamId,
                                     @RequestParam(required = false) TaskSearch.Due due,
                                     @RequestParam(defaultValue = "0") @Min(0) int page,
                                     @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return queries.listMine(actor, status, teamId, due, page, size);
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

    /**
     * GET /api/v1/tasks/{taskId}
     * Mục đích: Chi tiết việc kèm nguồn gốc (UC-TASK-06 bước 3, UC-TASK-08). Quyền: BR-TASK-05; không có quyền trả 404.
     */
    @GetMapping("/{taskId}")
    public TaskDetailResponse get(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId) {
        return queries.get(actor, taskId);
    }

    /**
     * PATCH /api/v1/tasks/{taskId}
     * Mục đích: Sửa tiêu đề, mô tả, người phụ trách, hạn, ưu tiên (UC-TASK-04). Quyền: BR-TASK-02.
     * Trường vắng mặt giữ nguyên; assigneeId null là bỏ người phụ trách. Đổi hạn thì đặt lại cờ nhắc hạn.
     * Lỗi: 400 VALIDATION_ERROR, ASSIGNEE_NOT_TEAM_MEMBER; 403; 404; 409 INVALID_STATE, CONCURRENT_UPDATE;
     * 503 TEAM_SERVICE_UNAVAILABLE.
     */
    @PatchMapping("/{taskId}")
    public TaskDetailResponse update(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId,
                                     @Valid @RequestBody UpdateTaskRequest request) {
        return taskService.update(actor, taskId, request);
    }

    /**
     * GET /api/v1/tasks/{taskId}/history
     * Mục đích: Lịch sử thay đổi và ghi chú tiến độ, mới nhất trước. Quyền: BR-TASK-05. Lỗi: 404 NOT_FOUND.
     */
    @GetMapping("/{taskId}/history")
    public List<TaskHistoryResponse> history(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId) {
        return queries.history(actor, taskId);
    }

    /** POST /api/v1/tasks/{taskId}/start: OPEN sang IN_PROGRESS (BR-TASK-03). Lỗi: 403, 404, 409 TransitionConflict. */
    @PostMapping("/{taskId}/start")
    public TaskDetailResponse start(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId,
                                    @Valid @RequestBody TransitionRequest request) {
        return taskService.transition(actor, taskId, Transition.START, request);
    }

    /** POST /api/v1/tasks/{taskId}/complete: IN_PROGRESS sang DONE (BR-TASK-03); từ OPEN trả INVALID_TRANSITION. */
    @PostMapping("/{taskId}/complete")
    public TaskDetailResponse complete(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId,
                                       @Valid @RequestBody TransitionRequest request) {
        return taskService.transition(actor, taskId, Transition.COMPLETE, request);
    }

    /** POST /api/v1/tasks/{taskId}/reopen: DONE sang IN_PROGRESS, kèm lý do tùy chọn (UC-TASK-05 A1). */
    @PostMapping("/{taskId}/reopen")
    public TaskDetailResponse reopen(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId,
                                     @Valid @RequestBody TransitionRequest request) {
        return taskService.transition(actor, taskId, Transition.REOPEN, request);
    }

    /** POST /api/v1/tasks/{taskId}/cancel: OPEN hoặc IN_PROGRESS sang CANCELLED (BR-TASK-04, UC-TASK-05 A2). */
    @PostMapping("/{taskId}/cancel")
    public TaskDetailResponse cancel(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId,
                                     @Valid @RequestBody TransitionRequest request) {
        return taskService.transition(actor, taskId, Transition.CANCEL, request);
    }

    /**
     * POST /api/v1/tasks/{taskId}/notes
     * Mục đích: Người phụ trách ghi chú tiến độ, không đổi trạng thái (UC-TASK-05 A3). Trả 201 với dòng lịch sử mới.
     * Lỗi: 400, 403, 404, 409 INVALID_STATE (việc SUGGESTED, CANCELLED, REJECTED).
     */
    @PostMapping("/{taskId}/notes")
    @ResponseStatus(HttpStatus.CREATED)
    public TaskHistoryResponse addNote(@AuthenticationPrincipal Actor actor, @PathVariable UUID taskId,
                                       @Valid @RequestBody AddNoteRequest request) {
        return taskService.addNote(actor, taskId, request);
    }

    /** sort lặp lại dạng field,dir; đọc thô vì Spring tách "dueAt,asc" thành hai phần tử khi bind vào List. */
    private static List<String> sortParams(HttpServletRequest request) {
        String[] values = request.getParameterValues("sort");
        return values == null ? List.of() : Arrays.asList(values);
    }
}
