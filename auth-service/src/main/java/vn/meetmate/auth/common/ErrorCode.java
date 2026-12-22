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
    IDENTITY_PROVIDER_UNAVAILABLE(503),

    /** UC-AUTH-01 E1: email đã có tài khoản. */
    EMAIL_ALREADY_REGISTERED(409),
    /** Gửi OTP trước 60 giây hoặc quá 5 lần mỗi giờ (C15 V01), kèm retryAfterSeconds. */
    OTP_RATE_LIMITED(429),
    /** OTP sai, kèm remainingAttempts. */
    OTP_INVALID(400),
    /** Sai OTP lần thứ 5, OTP bị hủy (V01). */
    OTP_ATTEMPTS_EXCEEDED(400),
    /** OTP hết hạn, đã dùng hoặc đã bị thay bằng mã mới. */
    OTP_EXPIRED(400),
    /** verificationToken hoặc resetToken hết hạn, đã dùng hoặc không khớp. */
    VERIFICATION_EXPIRED(400),
    /** Mật khẩu không theo V02. */
    WEAK_PASSWORD(400),
    /** SMTP không gửi được email OTP (UC-AUTH-01 E8). */
    EMAIL_DELIVERY_FAILED(503),
    /** Ảnh đại diện không phải png, jpg hoặc quá 2 MB (UC-AUTH-05 E1). */
    INVALID_AVATAR(400),
    /** Admin tự khóa tài khoản của mình (UC-ADM-01 E2). */
    CANNOT_DISABLE_SELF(409);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
