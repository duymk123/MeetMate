package vn.meetmate.focus.dto.response;

import vn.meetmate.focus.common.AppCategory;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.common.WarningStatus;
import vn.meetmate.focus.entity.FocusWarning;
import vn.meetmate.focus.entity.WarningDispute;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

/** Một cảnh báo (Warning trong OpenAPI). appCategory, catalogItemKey, catalogItemName chỉ có với S1. */
public record WarningResponse(UUID warningId, UUID sessionId, UUID meetingId, UUID userId, SignalType signal,
                              AppCategory appCategory, String catalogItemKey, String catalogItemName,
                              Instant startedAt, Instant endedAt, Long durationSeconds, long offsetMs,
                              BigDecimal confidence, WarningStatus status, DisputeResponse dispute) {

    /**
     * @param dispute  null khi chưa có giải trình
     * @param itemName tên mục danh mục theo catalogItemKey, null khi không có
     */
    public static WarningResponse from(FocusWarning warning, WarningDispute dispute, String itemName) {
        return new WarningResponse(warning.getId(), warning.getSessionId(), warning.getMeetingId(),
                warning.getUserId(), warning.getSignalType(), warning.getAppCategory(), warning.getCatalogItemKey(),
                itemName, warning.getStartedAt(), warning.getEndedAt(),
                warning.getEndedAt() == null ? null
                        : Duration.between(warning.getStartedAt(), warning.getEndedAt()).toSeconds(),
                warning.getOffsetMs(), warning.getConfidence(), warning.getStatus(),
                dispute == null ? null : DisputeResponse.from(dispute));
    }
}
