package vn.meetmate.notification.exception;

import vn.meetmate.notification.common.ErrorCode;

import java.util.Map;

/** Lỗi nghiệp vụ có mã ổn định. extra là trường phụ ghi phẳng vào ErrorResponse, không chứa dữ liệu nhạy cảm. */
public class BusinessException extends RuntimeException {
    private final ErrorCode errorCode;
    private final Map<String, Object> extra;

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode, message, Map.of());
    }

    public BusinessException(ErrorCode errorCode, String message, Map<String, Object> extra) {
        super(message);
        this.errorCode = errorCode;
        this.extra = Map.copyOf(extra);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Map<String, Object> getExtra() {
        return extra;
    }
}
