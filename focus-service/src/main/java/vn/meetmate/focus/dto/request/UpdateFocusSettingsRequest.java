package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.SignalType;

import java.util.Map;

/**
 * Body của PUT /admin/focus/settings (FocusSettings trong OpenAPI). Đủ ba mức, mỗi mức đủ bốn tín hiệu và thứ tự giữa
 * các mức do service kiểm, để lỗi chỉ đúng ô như levels.STRICT.S1_OFF_MEETING_APP.nudgeAfterSeconds. updatedAt,
 * updatedBy client gửi kèm thì bỏ qua.
 */
public record UpdateFocusSettingsRequest(@NotNull Map<FocusLevel, Map<SignalType, ThresholdInput>> levels,
                                         @NotNull @Min(3) @Max(14) Integer disputeWindowDays,
                                         @NotNull @Min(3) @Max(14) Integer reviewWindowDays,
                                         @NotNull Long version) {

    public record ThresholdInput(Integer nudgeAfterSeconds, Integer warnAfterSeconds) {
    }
}
