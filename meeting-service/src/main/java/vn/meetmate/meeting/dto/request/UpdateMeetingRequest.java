package vn.meetmate.meeting.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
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
import java.util.Optional;
import java.util.UUID;

/**
 * UpdateMeetingRequest (UC-MEET-02). Trường bỏ trống giữ nguyên giá trị cũ; trường trong focusPolicy cũng vậy.
 * inviteeIds là danh sách đầy đủ sau khi sửa, chủ trì luôn được giữ. externalMeetingUrl: không gửi là giữ nguyên,
 * gửi null là xóa link. version là version của MeetingDetail người dùng đang sửa.
 */
public record UpdateMeetingRequest(
        @Size(min = 3, max = 200) @Pattern(regexp = "(?s).*\\S.*", message = "must not be blank") String title,
        @Size(max = 2000) String description,
        Instant scheduledStartAt,
        @Min(15) @Max(240) Integer expectedDurationMinutes,
        @Size(max = 20) List<@NotBlank @Size(max = 200) String> agenda,
        @Size(max = 50) List<@NotNull UUID> inviteeIds,
        CaptureMode captureMode,
        CallMode callMode,
        @Valid FocusPolicyInput focusPolicy,
        // Desktop mở link này bằng trình duyệt: chỉ nhận http, https.
        @JsonDeserialize(using = NullableStringDeserializer.class)
        Optional<@Size(max = 500) @Pattern(regexp = "https?://\\S+", message = "must be an http or https URL") String>
                externalMeetingUrl,
        @NotNull Long version) {

    /** IMPORT chỉ do /meetings/imports đặt (LiveCaptureMode trong OpenAPI). */
    @JsonIgnore
    @AssertTrue(message = "must be PER_DEVICE, HOST_LOOPBACK or ROOM")
    public boolean isCaptureModeLive() {
        return captureMode != CaptureMode.IMPORT;
    }
}
