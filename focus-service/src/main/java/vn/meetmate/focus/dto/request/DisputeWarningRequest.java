package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.NotNull;
import org.hibernate.validator.constraints.CodePointLength;

/** Body của POST /focus/warnings/{warningId}/disputes (UC-FOCUS-07). Bỏ khoảng trắng hai đầu rồi mới đếm ký tự. */
public record DisputeWarningRequest(@NotNull @CodePointLength(min = 10, max = 1000) String reason) {
    public DisputeWarningRequest {
        reason = reason == null ? null : reason.strip();
    }

    /** Lý do có thể chứa chuyện riêng: không để record tự in ra log. */
    @Override
    public String toString() {
        return "DisputeWarningRequest[reason=***]";
    }
}
