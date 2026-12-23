package vn.meetmate.meeting.common;

/**
 * Mã lỗi ổn định kèm HTTP status (mục 9.5 COMMON-ARCHITECTURE). Mã riêng của meeting-service lấy từ
 * docs/api/meeting-service-openapi.yaml, thêm khi làm use case tương ứng.
 */
public enum ErrorCode {
    VALIDATION_ERROR(400),
    /** UC-SUM-05 E3: biên bản chưa có phiên bản hoặc mọi phần đều trống. */
    MINUTES_EMPTY(400),
    /** UC-MEET-01 E2: có người được mời không là thành viên nhóm, kèm userIds. */
    INVITEE_NOT_TEAM_MEMBER(400),
    /** UC-MEET-01 E3: nhóm không cho bật camera (UC-TEAM-06). */
    CAMERA_NOT_ALLOWED_BY_TEAM(400),
    UNAUTHORIZED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    /** API nội bộ: người này không có trong danh sách mời của cuộc họp. */
    NOT_A_PARTICIPANT(404),
    METHOD_NOT_ALLOWED(405),
    /** Thao tác không hợp lệ ở trạng thái hiện tại của cuộc họp, kèm currentStatus. */
    INVALID_STATE(409),
    /** Cùng Idempotency-Key, nội dung khác. */
    IDEMPOTENCY_KEY_REUSED(409),
    /** Sai version (khóa lạc quan), lock timeout hoặc deadlock; thử lại an toàn. */
    CONCURRENT_UPDATE(409),
    /** UC-MEET-04 E1: termsVersion gửi lên khác phiên bản hiện tại (chủ trì vừa sửa chính sách). */
    TERMS_OUTDATED(409),
    /**
     * UC-MEET-05 E1: chưa đồng ý termsVersion hiện tại (BR-MEET-06). UC-MEET-10 E2 dùng cùng mã với 400 qua
     * BusinessException.withStatus.
     */
    CONSENT_REQUIRED(409),
    /** UC-MEET-05 E3: cuộc họp SCHEDULED chưa tới thời điểm mở theo V06, kèm opensAt. */
    MEETING_NOT_OPEN_YET(409),
    /** UC-MEET-06: chủ trì phải đang JOINED mới bắt đầu được. */
    HOST_NOT_JOINED(409),
    /** UC-MEET-08: tối đa 100 bookmark một cuộc họp. */
    BOOKMARK_LIMIT_REACHED(409),
    /** UC-SUM-04 E1: đã tạo lại đủ 5 lần (V11). */
    REPROCESS_LIMIT_REACHED(409),
    /** UC-SUM-04 E2: job AI của cuộc họp đang chạy hoặc chưa được tạo. */
    PROCESSING_IN_PROGRESS(409),
    /** UC-MEET-10 E4: recordingId không thuộc người gọi, khác nhóm, chưa sẵn sàng hoặc đã dùng. */
    RECORDING_NOT_READY(409),
    /** UC-SUM-02 E2: biên bản đã bị xóa theo thời gian lưu. */
    MINUTES_EXPIRED(410),
    /** UC-SUM-04 E3: phiên âm đã hết thời gian lưu. */
    TRANSCRIPT_EXPIRED(410),
    RATE_LIMITED(429),
    INTERNAL_ERROR(500),
    /** UC-SUM-06: dựng file xuất lỗi; desktop cho thử lại. */
    EXPORT_FAILED(500),
    /** Service phụ thuộc tạm thời không phản hồi. */
    SERVICE_UNAVAILABLE(503),
    /** team-service timeout, 5xx hoặc không kết nối được (UC-MEET-01 E4). */
    TEAM_SERVICE_UNAVAILABLE(503),
    /** UC-SUM-04 E4: ai-service không nhận yêu cầu tạo lại; không tính vào V11. */
    AI_SERVICE_UNAVAILABLE(503),
    /** UC-MEET-05 E6: server chưa có khóa LiveKit nên không cấp được vé gọi (C18). */
    CALL_SERVICE_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }
}
