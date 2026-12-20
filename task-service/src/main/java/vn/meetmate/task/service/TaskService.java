package vn.meetmate.task.service;

import vn.meetmate.task.common.Actor;
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.dto.response.TaskDetailResponse;

/** Công việc tạo tay và thao tác trên một việc. */
public interface TaskService {

    /** created false khi gửi lại cùng Idempotency-Key và cùng nội dung (P9). */
    record CreateResult(TaskDetailResponse task, boolean created) {
    }

    /** UC-TASK-03: tạo việc OPEN, phát task.assigned nếu có người phụ trách. */
    CreateResult create(Actor actor, CreateTaskRequest request, String idempotencyKey);
}
