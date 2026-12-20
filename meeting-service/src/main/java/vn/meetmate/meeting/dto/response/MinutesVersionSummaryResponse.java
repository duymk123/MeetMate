package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.MinutesSource;

import java.time.Instant;

/** MinutesVersionSummary: một dòng lịch sử phiên bản. createdBy null với nguồn AI. */
public record MinutesVersionSummaryResponse(int versionNumber,
                                            MinutesSource source,
                                            PersonRef createdBy,
                                            Instant createdAt,
                                            boolean published) {
}
