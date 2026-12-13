package vn.meetmate.notification.common;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Format lỗi thống nhất {code, message, timestamp, path} (docs/api/README.md). fieldErrors chỉ có với
 * VALIDATION_ERROR; extra chứa trường phụ theo code (remainingAttempts, retryAfterSeconds...) và được ghi phẳng.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"code", "message", "timestamp", "path", "fieldErrors"})
public final class ErrorResponse {
    private final String code;
    private final String message;
    private final Instant timestamp;
    private final String path;
    private final List<FieldError> fieldErrors;
    private final Map<String, Object> extra;

    public ErrorResponse(String code, String message, Instant timestamp, String path) {
        this(code, message, timestamp, path, null, null);
    }

    public ErrorResponse(String code, String message, Instant timestamp, String path,
                         List<FieldError> fieldErrors, Map<String, Object> extra) {
        this.code = code;
        this.message = message;
        this.timestamp = timestamp;
        this.path = path;
        this.fieldErrors = fieldErrors == null ? null : List.copyOf(fieldErrors);
        this.extra = extra == null ? Map.of() : Map.copyOf(extra);
    }

    public String getCode() {
        return code;
    }

    public String getMessage() {
        return message;
    }

    public Instant getTimestamp() {
        return timestamp;
    }

    public String getPath() {
        return path;
    }

    public List<FieldError> getFieldErrors() {
        return fieldErrors;
    }

    @JsonAnyGetter
    public Map<String, Object> getExtra() {
        return extra;
    }

    /** code là tên constraint viết hoa (NOT_BLANK, SIZE...). */
    public record FieldError(String field, String code, String message) {
    }
}
