package vn.meetmate.meeting.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.common.CaptureMode;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * CreateMeetingRequest (UC-MEET-01). Người tạo là chủ trì, lấy từ JWT. Trường bỏ trống lấy mặc định: họp ngay khi
 * thiếu scheduledStartAt, 60 phút, mời mọi thành viên nhóm, PER_DEVICE, EXTERNAL, chính sách giám sát của nhóm.
 * callMode mặc định EXTERNAL để bản desktop cũ, chưa có gọi video, vẫn tạo được cuộc họp như trước. Quy tắc
 * liên trường (giờ bắt đầu, camera, callMode) kiểm ở MeetingServiceImpl.
 */
public record CreateMeetingRequest(
        @NotNull UUID teamId,
        @NotBlank @Size(min = 3, max = 200) String title,
        @Size(max = 2000) String description,
        Instant scheduledStartAt,
        @Min(15) @Max(240) Integer expectedDurationMinutes,
        @Size(max = 20) List<@NotBlank @Size(max = 200) String> agenda,
        @Size(max = 50) List<@NotNull UUID> inviteeIds,
        CaptureMode captureMode,
        CallMode callMode,
        @Valid FocusPolicyInput focusPolicy,
        // Desktop mở link này bằng trình duyệt: chỉ nhận http, https.
        @Size(max = 500) @Pattern(regexp = "https?://\\S+", message = "must be an http or https URL")
        String externalMeetingUrl) {

    /** IMPORT chỉ do /meetings/imports đặt (LiveCaptureMode trong OpenAPI). */
    @JsonIgnore
    @AssertTrue(message = "must be PER_DEVICE, HOST_LOOPBACK or ROOM")
    public boolean isCaptureModeLive() {
        return captureMode != CaptureMode.IMPORT;
    }
}
