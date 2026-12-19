package vn.meetmate.focus.dto.response;

import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.entity.FocusParticipantReport;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Số liệu của một người trong báo cáo (ParticipantReport trong OpenAPI). Map chỉ có khóa của tín hiệu có cảnh báo. */
public record ParticipantReportResponse(UUID userId, String displayName, int monitoredSeconds, int selfPausedSeconds,
                                        BigDecimal focusRatio, Map<SignalType, Integer> warningCounts,
                                        Map<SignalType, Integer> distractedSeconds,
                                        List<SignalType> unavailableSignals, long pendingDisputes) {

    public static ParticipantReportResponse from(FocusParticipantReport report, long pendingDisputes) {
        return new ParticipantReportResponse(report.getUserId(), report.getDisplayName(),
                report.getMonitoredSeconds(), report.getSelfPausedSeconds(), report.getFocusRatio(),
                report.getWarningCounts(), report.getDistractedSeconds(), report.getUnavailableSignals(),
                pendingDisputes);
    }
}
