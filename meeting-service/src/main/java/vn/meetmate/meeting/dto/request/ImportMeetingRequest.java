package vn.meetmate.meeting.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * ImportMeetingRequest (UC-MEET-10). Người gọi là chủ trì. participantIds bỏ trống thì chỉ có chủ trì. consentConfirmed
 * false trả CONSENT_REQUIRED (E2), kiểm ở MeetingServiceImpl cùng occurredAt không ở tương lai.
 */
public record ImportMeetingRequest(
        @NotNull UUID teamId,
        @NotBlank @Size(min = 3, max = 200) String title,
        @NotNull Instant occurredAt,
        @Size(max = 50) List<@NotNull UUID> participantIds,
        @Size(max = 20) List<@NotBlank @Size(max = 200) String> agenda,
        @NotNull UUID recordingId,
        @NotNull Boolean consentConfirmed) {
}
