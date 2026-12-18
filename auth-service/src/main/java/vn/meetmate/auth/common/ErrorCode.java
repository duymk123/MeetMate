package vn.meetmate.auth.common;

/**
 * Mã lỗi ổn định kèm HTTP status (mục 9.5 COMMON-ARCHITECTURE). Mã riêng của auth-service lấy từ
 * docs/api/auth-service-openapi.yaml, thêm khi làm use case tương ứng.
 */
public enum ErrorCode {
    VALIDATION_ERROR(400),
    UNAUTHORIZED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    METHOD_NOT_ALLOWED(405),
    /** Cùng Idempotency-Key, nội dung khác. */
    IDEMPOTENCY_KEY_REUSED(409),
    /** Sai version (khóa lạc quan), lock timeout hoặc deadlock; thử lại an toàn. */
    CONCURRENT_UPDATE(409),
    RATE_LIMITED(429),
    INTERNAL_ERROR(500),
    /** Service phụ thuộc tạm thời không phản hồi. */
    SERVICE_UNAVAILABLE(503),

    /** UC-AUTH-02 E1: sai email hoặc mật khẩu, không nói rõ sai trường nào. */
    INVALID_CREDENTIALS(401),
    /** Refresh token hết hạn, đã dùng hoặc phiên đã bị thu hồi (BR-AUTH-06). */
    INVALID_REFRESH_TOKEN(401),
    /** Tài khoản bị admin khóa (UC-AUTH-02 E3). */
    ACCOUNT_DISABLED(403),
    /** Khóa tạm sau 5 lần đăng nhập sai (C15 V03), kèm retryAfterSeconds. */
    ACCOUNT_TEMPORARILY_LOCKED(423),
    /** Keycloak không phản hồi hoặc trả lỗi không mong đợi. */
    IDENTITY_PROVIDER_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
