package vn.meetmate.focus.common;

/**
 * Mã lỗi ổn định kèm HTTP status (mục 9.5 COMMON-ARCHITECTURE). Mã riêng của focus-service lấy từ
 * docs/api/focus-service-openapi.yaml, thêm khi làm use case tương ứng.
 */
public enum ErrorCode {
    VALIDATION_ERROR(400),
    UNAUTHORIZED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    METHOD_NOT_ALLOWED(405),
    /** Tín hiệu không bật trong chính sách của cuộc họp (UC-FOCUS-04 E2). */
    SIGNAL_NOT_ENABLED(400),
    /** Trạng thái hiện tại không cho thao tác này. */
    INVALID_STATE(409),
    /** Chưa đồng ý điều khoản hiện tại của cuộc họp (UC-FOCUS-02). */
    CONSENT_REQUIRED(409),
    /** Cuộc họp tắt giám sát (UC-FOCUS-01). */
    FOCUS_NOT_ENABLED(409),
    /** Cuộc họp chưa kết thúc hoặc báo cáo chưa tạo xong (UC-FOCUS-05). */
    REPORT_NOT_READY(409),
    /** Hết hạn giải trình (UC-FOCUS-07 E1). */
    DISPUTE_WINDOW_CLOSED(409),
    /** Cảnh báo đã có giải trình (UC-FOCUS-07 E2). */
    DISPUTE_ALREADY_EXISTS(409),
    /** Hết hạn xử lý giải trình (UC-FOCUS-08). */
    DISPUTE_REVIEW_CLOSED(409),
    /** Khóa mục danh mục đã có (UC-ADM-03). */
    CATALOG_ITEM_EXISTS(409),
    /** Mục hệ thống nhóm MEETING, không xóa được (BR-FOCUS-06). */
    CATALOG_ITEM_PROTECTED(409),
    /** Cùng Idempotency-Key, nội dung khác. */
    IDEMPOTENCY_KEY_REUSED(409),
    /** Sai version (khóa lạc quan), lock timeout hoặc deadlock; thử lại an toàn. */
    CONCURRENT_UPDATE(409),
    /** Dữ liệu giám sát từng người đã bị xóa (BR-FOCUS-05). */
    FOCUS_REPORT_EXPIRED(410),
    RATE_LIMITED(429),
    INTERNAL_ERROR(500),
    /** Service phụ thuộc tạm thời không phản hồi. */
    SERVICE_UNAVAILABLE(503),
    /** Không hỏi được meeting-service khi mở phiên. */
    MEETING_SERVICE_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
