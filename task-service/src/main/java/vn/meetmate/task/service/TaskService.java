package vn.meetmate.task.service;

import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.request.AddNoteRequest;
import vn.meetmate.task.dto.request.CreateTaskRequest;
import vn.meetmate.task.dto.request.TransitionRequest;
import vn.meetmate.task.dto.request.UpdateTaskRequest;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskHistoryResponse;

import java.util.Set;
import java.util.UUID;

/** Công việc tạo tay và thao tác trên một việc. */
public interface TaskService {

    /** created false khi gửi lại cùng Idempotency-Key và cùng nội dung (P9). */
    record CreateResult(TaskDetailResponse task, boolean created) {
    }

    /** Các chuyển trạng thái của UC-TASK-05 (mục 9.4 SYSTEM-OVERVIEW). */
    enum Transition {
        START(Set.of(TaskStatus.OPEN), TaskStatus.IN_PROGRESS),
        COMPLETE(Set.of(TaskStatus.IN_PROGRESS), TaskStatus.DONE),
        REOPEN(Set.of(TaskStatus.DONE), TaskStatus.IN_PROGRESS),
        CANCEL(Set.of(TaskStatus.OPEN, TaskStatus.IN_PROGRESS), TaskStatus.CANCELLED);

        private final Set<TaskStatus> from;
        private final TaskStatus to;

        Transition(Set<TaskStatus> from, TaskStatus to) {
            this.from = from;
            this.to = to;
        }

        public Set<TaskStatus> from() {
            return from;
        }

        public TaskStatus to() {
            return to;
        }
    }

    /** UC-TASK-03: tạo việc OPEN, phát task.assigned nếu có người phụ trách. */
    CreateResult create(Actor actor, CreateTaskRequest request, String idempotencyKey);

    /** UC-TASK-04: sửa trường, đổi người phụ trách, đổi hạn. */
    TaskDetailResponse update(Actor actor, UUID taskId, UpdateTaskRequest request);

    /** UC-TASK-05: chuyển trạng thái, phát task.status-changed. */
    TaskDetailResponse transition(Actor actor, UUID taskId, Transition transition, TransitionRequest request);

    /** UC-TASK-05 A3: người phụ trách ghi chú tiến độ. */
    TaskHistoryResponse addNote(Actor actor, UUID taskId, AddNoteRequest request);
}
