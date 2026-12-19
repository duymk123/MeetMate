package vn.meetmate.meeting.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/** Body POST /api/v1/meetings/{meetingId}/consent (UC-MEET-04). termsVersion là phiên bản desktop đã hiện. */
public record ConsentRequest(@NotNull @Min(1) Integer termsVersion) {
}
