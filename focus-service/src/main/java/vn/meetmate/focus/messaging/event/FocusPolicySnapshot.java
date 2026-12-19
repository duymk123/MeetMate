package vn.meetmate.focus.messaging.event;

import jakarta.validation.constraints.NotNull;
import vn.meetmate.focus.common.FocusLevel;

import java.util.List;

/** focusPolicy của meeting.started và meeting.ended (docs/kafka/events.md). */
public record FocusPolicySnapshot(@NotNull Boolean enabled,
                                  @NotNull FocusLevel level,
                                  @NotNull Boolean cameraEnabled,
                                  @NotNull List<@NotNull String> appExceptions) {
}
