package vn.meetmate.task.common;

/**
 * Mã lỗi ổn định kèm HTTP status (mục 9.5 COMMON-ARCHITECTURE). Mã riêng của task-service lấy từ
 * docs/api/task-service-openapi.yaml, thêm khi làm use case tương ứng.
 */
public enum ErrorCode {
    VALIDATION_ERROR(400),
    /** BR-TASK-01: người phụ trách không còn là thành viên nhóm. */
    ASSIGNEE_NOT_TEAM_MEMBER(400),
    UNAUTHORIZED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    METHOD_NOT_ALLOWED(405),
    /** Cùng Idempotency-Key, nội dung khác. */
    IDEMPOTENCY_KEY_REUSED(409),
    /** Sai version (khóa lạc quan), lock timeout hoặc deadlock; thử lại an toàn. */
    CONCURRENT_UPDATE(409),
    /** UC-TASK-02 E3: việc không còn ở trạng thái cần cho thao tác. */
    INVALID_STATE(409),
    /** UC-TASK-05 E2: chuyển không có trong máy trạng thái (mục 9.4), kèm currentStatus. */
    INVALID_TRANSITION(409),
    RATE_LIMITED(429),
    INTERNAL_ERROR(500),
    /** Service phụ thuộc tạm thời không phản hồi. */
    SERVICE_UNAVAILABLE(503),
    /** team-service timeout, 5xx hoặc không kết nối được. */
    TEAM_SERVICE_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
