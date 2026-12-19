package vn.meetmate.focus.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Dữ liệu giám sát của một người trong một cuộc họp (ParticipantFocusDetail trong OpenAPI).
 *
 * @param report          null khi chưa có báo cáo, hoặc người này không có khoảng nào được giám sát
 * @param disputeDeadline null khi chưa có báo cáo
 * @param warnings        theo thời điểm bắt đầu
 */
public record ParticipantFocusDetail(UUID meetingId, String meetingTitle, UUID userId,
                                     ParticipantReportResponse report, Instant disputeDeadline,
                                     List<WarningResponse> warnings) {
}
