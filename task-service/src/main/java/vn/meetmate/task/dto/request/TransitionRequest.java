package vn.meetmate.task.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

/** requestBodies.Transition: version của việc đang xem, lý do tùy chọn (mở lại, hủy). */
public record TransitionRequest(@NotNull @PositiveOrZero Long version, @Size(max = 500) String reason) {

    /** Lý do rỗng coi như không có. */
    public String reasonOrNull() {
        return reason == null || reason.isBlank() ? null : reason.strip();
    }
}
