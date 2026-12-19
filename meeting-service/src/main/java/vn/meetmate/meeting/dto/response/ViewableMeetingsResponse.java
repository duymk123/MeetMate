package vn.meetmate.meeting.dto.response;

import java.util.List;
import java.util.UUID;

/** GET /internal/meetings/viewable: id cuộc họp một người được xem phiên âm trong một nhóm (UC-TRANS-03). */
public record ViewableMeetingsResponse(List<UUID> meetingIds) {
}
