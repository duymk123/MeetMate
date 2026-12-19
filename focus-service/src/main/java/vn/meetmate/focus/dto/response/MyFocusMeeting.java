package vn.meetmate.focus.dto.response;

import java.time.Instant;
import java.util.UUID;

/**
 * Một dòng của GET /focus/me/meetings (MyFocusMeetingPage trong OpenAPI).
 *
 * @param endedAt         null khi cuộc họp đang diễn ra
 * @param warningCount    không tính cảnh báo DISMISSED, khớp với warningCounts của báo cáo
 * @param disputeDeadline null khi chưa có báo cáo
 */
public record MyFocusMeeting(UUID meetingId, String meetingTitle, Instant endedAt, long warningCount,
                             Instant disputeDeadline) {
}
