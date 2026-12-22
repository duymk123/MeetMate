package vn.meetmate.task.dto.response;

import vn.meetmate.task.common.TaskStatus;

/** Chỉ chuyển tiêu đề và trạng thái để tránh gợi ý lại việc đã xử lý (UC-SUM-04 A1). */
public record ExtractionTaskResponse(String title, TaskStatus status) {
}
