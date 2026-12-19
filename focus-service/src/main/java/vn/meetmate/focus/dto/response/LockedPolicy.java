package vn.meetmate.focus.dto.response;

import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.entity.MeetingFocusPolicy;
import vn.meetmate.focus.entity.Threshold;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** LockedPolicy (focus-service-openapi.yaml): chính sách đã khóa, focus engine chạy theo đúng các giá trị này. */
public record LockedPolicy(UUID meetingId, FocusLevel level, boolean cameraEnabled, List<SignalType> enabledSignals,
                           Map<SignalType, Threshold> thresholds, List<String> appExceptions) {
    public static LockedPolicy from(MeetingFocusPolicy policy) {
        return new LockedPolicy(policy.getMeetingId(), policy.getLevel(), policy.isCameraEnabled(),
                policy.getEnabledSignals(), policy.getThresholds(), policy.getAppExceptions());
    }
}
