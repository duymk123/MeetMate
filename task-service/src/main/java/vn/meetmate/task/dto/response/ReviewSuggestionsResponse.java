package vn.meetmate.task.dto.response;

import java.util.List;
import java.util.UUID;

/** ReviewSuggestionsResult: kết quả từng việc; việc lỗi không làm hỏng việc khác. */
public record ReviewSuggestionsResponse(List<Result> results) {

    public enum Outcome {
        ACCEPTED,
        REJECTED,
        FAILED
    }

    /** errorCode chỉ có khi FAILED; task là trạng thái hiện tại nếu việc còn tồn tại. */
    public record Result(UUID taskId, Outcome outcome, String errorCode, TaskDetailResponse task) {
    }
}
