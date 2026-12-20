package vn.meetmate.task.dto.response;

import java.util.List;

/** GET /tasks/suggestions. pendingCount là số việc SUGGESTED, desktop cảnh báo trước khi phát hành biên bản. */
public record SuggestionListResponse(int pendingCount, List<TaskDetailResponse> items) {
}
