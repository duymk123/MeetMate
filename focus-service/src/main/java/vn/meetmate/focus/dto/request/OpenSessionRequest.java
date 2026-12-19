package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import vn.meetmate.focus.common.SignalType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Body của POST /focus/sessions (UC-FOCUS-02). clientStartedAt chỉ là mốc trên máy: openedAt lấy giờ server, vì nó
 * phải so được với occurredAt của participant.left.
 */
public record OpenSessionRequest(@NotNull UUID meetingId,
                                 @NotNull Instant clientStartedAt,
                                 List<@NotNull SignalType> unavailableSignals,
                                 @Size(max = 30) String appVersion) {
    public OpenSessionRequest {
        unavailableSignals = unavailableSignals == null ? List.of() : unavailableSignals;
    }
}
