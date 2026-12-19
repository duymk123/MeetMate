package vn.meetmate.focus.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Báo cáo tập trung của cả cuộc họp, chỉ chủ trì xem (MeetingFocusReport trong OpenAPI).
 *
 * @param participants theo tên; người không có giây nào được giám sát không có dòng
 * @param timeline     mọi cảnh báo theo thời điểm bắt đầu, gồm cả DISMISSED
 */
public record MeetingFocusReport(UUID meetingId, Instant generatedAt, Instant disputeDeadline, Instant reviewDeadline,
                                 List<ParticipantReportResponse> participants, List<WarningResponse> timeline) {
}
