package vn.meetmate.task.service;

import vn.meetmate.task.common.Actor;
import vn.meetmate.task.common.Priority;
import vn.meetmate.task.common.TaskStatus;
import vn.meetmate.task.dto.response.ExtractionTaskResponse;
import vn.meetmate.task.dto.response.TaskDetailResponse;
import vn.meetmate.task.dto.response.TaskHistoryResponse;
import vn.meetmate.task.dto.response.TaskPageResponse;
import vn.meetmate.task.dto.response.TaskSummaryResponse;
import vn.meetmate.task.repository.TaskSearch;

import java.util.List;
import java.util.UUID;

/** Xem việc (UC-TASK-06, UC-TASK-08). Không thay đổi dữ liệu. */
public interface TaskQueryService {

    /** Bộ lọc của GET /tasks. statuses rỗng là OPEN, IN_PROGRESS, DONE, CANCELLED. */
    record TeamFilter(UUID teamId, List<TaskStatus> statuses, UUID assigneeId, boolean unassigned, UUID meetingId,
                      TaskSearch.Due due, Priority priority, String query) {
    }

    /** Chi tiết kèm nguồn gốc; không có quyền xem trả NOT_FOUND (BR-TASK-05). */
    TaskDetailResponse get(Actor actor, UUID taskId);

    /** Lịch sử và ghi chú, mới nhất trước. */
    List<TaskHistoryResponse> history(Actor actor, UUID taskId);

    /** "Việc của tôi" trên mọi nhóm, mặc định OPEN, IN_PROGRESS, sắp theo hạn tăng dần. */
    TaskPageResponse listMine(Actor actor, List<TaskStatus> statuses, UUID teamId, TaskSearch.Due due, int page,
                              int size);

    /** "Việc của nhóm": thành viên nhóm, không có SUGGESTED, REJECTED. */
    TaskPageResponse listTeam(Actor actor, TeamFilter filter, List<String> sort, int page, int size);

    /** Việc OPEN, IN_PROGRESS, DONE của một cuộc họp theo thứ tự tạo, cho biên bản xuất (NEN-TASK-02). */
    List<TaskSummaryResponse> meetingTasks(UUID meetingId);

    /** UC-SUM-04 A1: giữ các việc đã xử lý, chỉ thay gợi ý chưa duyệt. */
    List<ExtractionTaskResponse> extractionTasks(UUID meetingId);
}
