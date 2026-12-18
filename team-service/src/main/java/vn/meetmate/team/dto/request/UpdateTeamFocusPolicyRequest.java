package vn.meetmate.team.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import vn.meetmate.team.common.FocusLevel;

import java.util.List;

/** UpdateTeamFocusPolicyRequest: mọi trường bắt buộc, appExceptions tối đa 50 khóa danh mục. */
public record UpdateTeamFocusPolicyRequest(@NotNull Boolean focusEnabledByDefault,
                                           @NotNull Boolean cameraAllowed,
                                           @NotNull FocusLevel defaultLevel,
                                           @NotNull @Size(max = 50) List<@NotNull String> appExceptions,
                                           @NotNull Long version) {
}
