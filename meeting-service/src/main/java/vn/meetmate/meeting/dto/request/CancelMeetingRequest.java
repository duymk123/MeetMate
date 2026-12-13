package vn.meetmate.meeting.dto.request;

import jakarta.validation.constraints.Size;

/** Body của POST /meetings/{meetingId}/cancel (UC-MEET-02 A1). Lý do tùy chọn. */
public record CancelMeetingRequest(@Size(max = 500) String reason) {
}
