package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.MinutesStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * MinutesView (UC-SUM-02). minutes là phiên bản người gọi được xem theo V10, null khi chưa có.
 * latestVersionNumber chỉ trả cho người được mời, null khi biên bản chưa có phiên bản nào.
 */
public record MinutesViewResponse(UUID meetingId,
                                  MinutesStatus status,
                                  MinutesVersionResponse minutes,
                                  Integer latestVersionNumber,
                                  Integer publishedVersionNumber,
                                  Instant publishedAt,
                                  PersonRef publishedBy,
                                  boolean canEdit,
                                  int regenerateRemaining,
                                  boolean transcriptAvailable,
                                  ProcessingStateResponse processing) {
}
