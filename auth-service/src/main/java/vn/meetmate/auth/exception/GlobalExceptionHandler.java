package vn.meetmate.auth.exception;

import vn.meetmate.auth.common.ErrorCode;
import vn.meetmate.auth.common.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.List;

/**
 * Chuyển mọi lỗi của controller thành ErrorResponse. Lỗi không lường trước trả INTERNAL_ERROR, chi tiết chỉ
 * vào log, response không lộ exception.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ErrorResponse> handleBusiness(BusinessException error, HttpServletRequest request) {
        ErrorCode code = error.getErrorCode();
        return ResponseEntity.status(code.httpStatus()).body(new ErrorResponse(code.name(), error.getMessage(),
                Instant.now(), request.getRequestURI(), null, error.getExtra()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleInvalidBody(MethodArgumentNotValidException error,
                                                           HttpServletRequest request) {
        List<ErrorResponse.FieldError> fields = error.getBindingResult().getFieldErrors().stream()
                .map(field -> new ErrorResponse.FieldError(field.getField(), constraintCode(field.getCode()),
                        field.getDefaultMessage()))
                .toList();
        return ResponseEntity.badRequest().body(new ErrorResponse(ErrorCode.VALIDATION_ERROR.name(),
                "Invalid request", Instant.now(), request.getRequestURI(), fields, null));
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, HandlerMethodValidationException.class,
            MissingRequestHeaderException.class, MissingServletRequestPartException.class, MultipartException.class})
    public ResponseEntity<ErrorResponse> handleValidation(Exception error, HttpServletRequest request) {
        String message = "Invalid request";
        if (error instanceof MethodArgumentTypeMismatchException mismatch) {
            message = mismatch.getName() + ": invalid value";
        } else if (error instanceof MissingServletRequestParameterException missing) {
            message = missing.getParameterName() + ": is required";
        } else if (error instanceof MissingRequestHeaderException missingHeader) {
            message = missingHeader.getHeaderName() + " header is required";
        } else if (error instanceof MissingServletRequestPartException missingPart) {
            message = missingPart.getRequestPartName() + ": is required";
        }
        return respond(ErrorCode.VALIDATION_ERROR, message, request);
    }

    /** Ảnh đại diện quá 2 MB (spring.servlet.multipart), UC-AUTH-05 E1. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleTooLarge(MaxUploadSizeExceededException error, HttpServletRequest request) {
        return respond(ErrorCode.INVALID_AVATAR, "Avatar must be a PNG or JPEG image up to 2 MB", request);
    }

    /** Sai version, lock wait timeout hoặc deadlock: transaction đã rollback, client thử lại an toàn. */
    @ExceptionHandler({ObjectOptimisticLockingFailureException.class, CannotAcquireLockException.class,
            PessimisticLockingFailureException.class})
    public ResponseEntity<ErrorResponse> handleLock(Exception error, HttpServletRequest request) {
        log.warn("Concurrent update on {}: {}", request.getRequestURI(), error.getClass().getSimpleName());
        return respond(ErrorCode.CONCURRENT_UPDATE, "Concurrent update, please retry", request);
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(NoResourceFoundException error, HttpServletRequest request) {
        return respond(ErrorCode.NOT_FOUND, "Resource not found", request);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleMethod(HttpRequestMethodNotSupportedException error,
                                                      HttpServletRequest request) {
        return respond(ErrorCode.METHOD_NOT_ALLOWED, "Method not allowed", request);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleUnexpected(Exception error, HttpServletRequest request) {
        log.error("Unexpected error on {}", request.getRequestURI(), error);
        return respond(ErrorCode.INTERNAL_ERROR, "Unexpected error", request);
    }

    private static ResponseEntity<ErrorResponse> respond(ErrorCode code, String message, HttpServletRequest request) {
        return ResponseEntity.status(code.httpStatus())
                .body(new ErrorResponse(code.name(), message, Instant.now(), request.getRequestURI()));
    }

    /** NotBlank thành NOT_BLANK, Size thành SIZE. */
    private static String constraintCode(String code) {
        if (code == null) {
            return "INVALID";
        }
        return code.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase();
    }
}
