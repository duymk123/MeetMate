package vn.meetmate.focus.exception;

import vn.meetmate.focus.common.ErrorCode;
import vn.meetmate.focus.common.ErrorResponse;

import java.util.List;
import java.util.Map;

/**
 * Lỗi nghiệp vụ có mã ổn định. extra là trường phụ ghi phẳng vào ErrorResponse, không chứa dữ liệu nhạy cảm.
 * fieldErrors chỉ có với VALIDATION_ERROR do service kiểm (luật cần đọc DB hoặc so nhiều trường).
 */
public class BusinessException extends RuntimeException {
    private final ErrorCode errorCode;
    private final Map<String, Object> extra;
    private final List<ErrorResponse.FieldError> fieldErrors;

    public BusinessException(ErrorCode errorCode, String message) {
        this(errorCode, message, Map.of());
    }

    public BusinessException(ErrorCode errorCode, String message, Map<String, Object> extra) {
        super(message);
        this.errorCode = errorCode;
        this.extra = Map.copyOf(extra);
        this.fieldErrors = null;
    }

    /** VALIDATION_ERROR kèm danh sách trường sai, không rỗng. */
    public BusinessException(List<ErrorResponse.FieldError> fieldErrors) {
        super("Invalid request");
        if (fieldErrors.isEmpty()) {
            throw new IllegalArgumentException("fieldErrors must not be empty");
        }
        this.errorCode = ErrorCode.VALIDATION_ERROR;
        this.extra = Map.of();
        this.fieldErrors = List.copyOf(fieldErrors);
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Map<String, Object> getExtra() {
        return extra;
    }

    /** null khi lỗi không gắn với trường nào. */
    public List<ErrorResponse.FieldError> getFieldErrors() {
        return fieldErrors;
    }
}
