package vn.meetmate.focus.dto.response;

import vn.meetmate.focus.common.FocusLevel;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.entity.FocusSettings;
import vn.meetmate.focus.entity.Threshold;

import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;

/** FocusSettings trong OpenAPI. Mức và tín hiệu luôn theo thứ tự của enum. updatedBy null với dòng seed. */
public record FocusSettingsResponse(Map<FocusLevel, Map<SignalType, Threshold>> levels, int disputeWindowDays,
                                    int reviewWindowDays, Instant updatedAt, UUID updatedBy, long version) {

    public static FocusSettingsResponse of(FocusSettings settings) {
        Map<FocusLevel, Map<SignalType, Threshold>> levels = new EnumMap<>(FocusLevel.class);
        settings.getLevels().forEach((level, signals) -> levels.put(level, new EnumMap<>(signals)));
        return new FocusSettingsResponse(levels, settings.getDisputeWindowDays(), settings.getReviewWindowDays(),
                settings.getUpdatedAt(), settings.getUpdatedBy(), settings.getVersion());
    }
}
