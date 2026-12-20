package vn.meetmate.meeting.exception;

import vn.meetmate.meeting.common.ErrorCode;

import java.util.Map;

/** Lỗi nghiệp vụ có mã ổn định. extra là trường phụ ghi phẳng vào ErrorResponse, không chứa dữ liệu nhạy cảm. */
public class BusinessException extends RuntimeException {
    private final ErrorCode errorCode;
    private final Map<String, Object> extra;
    private final int httpStatus;

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode, message, Map.of());
    }

    public BusinessException(ErrorCode errorCode, String message, Map<String, Object> extra) {
        this(errorCode, message, extra, errorCode.httpStatus());
    }

    private BusinessException(ErrorCode errorCode, String message, Map<String, Object> extra, int httpStatus) {
        super(message);
        this.errorCode = errorCode;
        this.extra = Map.copyOf(extra);
        this.httpStatus = httpStatus;
    }

    /** Cùng mã, HTTP status khác mặc định khi OpenAPI quy định (CONSENT_REQUIRED 400 ở UC-MEET-10). */
    public static BusinessException withStatus(ErrorCode errorCode, int httpStatus, String message) {
        return new BusinessException(errorCode, message, Map.of(), httpStatus);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Map<String, Object> getExtra() {
        return extra;
    }

    public int getHttpStatus() {
        return httpStatus;
    }
}
