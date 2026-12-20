package vn.meetmate.task.dto.response;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** TaskSource: bằng chứng của việc AI trích xuất. quote là nội dung phiên âm, không log (P13). */
public record TaskSourceResponse(UUID meetingId, String meetingTitle, Instant meetingDate, List<UUID> segmentIds,
                                 String quote, String speakerName, long startMs, BigDecimal confidence,
                                 String suggestedAssigneeName, String originalDueText) {
    @Override
    public String toString() {
        return "TaskSourceResponse[meetingId=" + meetingId + "]";
    }
}
