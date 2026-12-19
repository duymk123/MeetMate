package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.NotNull;
import vn.meetmate.focus.common.SignalType;

import java.util.List;

/** Body của PATCH /focus/sessions/{sessionId}: danh sách đầy đủ tín hiệu máy này không đo được lúc này. */
public record UpdateSessionRequest(@NotNull List<@NotNull SignalType> unavailableSignals) {
}
