package vn.meetmate.team.common;

/**
 * Mã lỗi ổn định kèm HTTP status (mục 9.5 COMMON-ARCHITECTURE). Mã riêng của team-service lấy từ
 * docs/api/team-service-openapi.yaml, thêm khi làm use case tương ứng.
 */
public enum ErrorCode {
    VALIDATION_ERROR(400),
    UNAUTHORIZED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    METHOD_NOT_ALLOWED(405),
    /** Cùng Idempotency-Key, nội dung khác. */
    IDEMPOTENCY_KEY_REUSED(409),
    TEAM_MEMBER_LIMIT_REACHED(409),
    CANNOT_REMOVE_SELF(409),
    /** UC-TEAM-05: trưởng nhóm phải chuyển quyền trước khi rời. */
    OWNER_CANNOT_LEAVE(409),
    NOT_A_TEAM_MEMBER(400),
    ALREADY_TEAM_MEMBER(409),
    INVITATION_NOT_FOUND(404),
    INVITATION_EXPIRED(410),
    INVALID_STATE(409),
    /** UC-TEAM-06 E2: mục ngoại lệ không có trong danh mục của focus-service. */
    UNKNOWN_APP_CATEGORY(400),
    /** focus-service không trả lời khi kiểm danh mục. */
    FOCUS_SERVICE_UNAVAILABLE(503),
    /** UC-TEAM-07 E2: chế độ LLM admin chưa bật (C04). */
    LLM_MODE_UNAVAILABLE(409),
    /** ai-service không trả lời khi kiểm chế độ LLM. */
    AI_SERVICE_UNAVAILABLE(503),
    /** Sai version (khóa lạc quan), lock timeout hoặc deadlock; thử lại an toàn. */
    CONCURRENT_UPDATE(409),
    RATE_LIMITED(429),
    INTERNAL_ERROR(500),
    /** Service phụ thuộc tạm thời không phản hồi. */
    SERVICE_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
