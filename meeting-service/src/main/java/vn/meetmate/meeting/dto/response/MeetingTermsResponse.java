package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.TermsSection;

import java.util.List;
import java.util.UUID;

/**
 * MeetingTerms trong OpenAPI: điều khoản phiên bản hiện tại sinh từ chính sách cuộc họp. myConsent là đồng ý của
 * người gọi với termsVersion này, null khi chưa đồng ý.
 */
public record MeetingTermsResponse(
        UUID meetingId,
        int termsVersion,
        CaptureMode captureMode,
        LlmMode llmMode,
        FocusPolicyResponse focusPolicy,
        List<TermsSection> sections,
        ConsentResponse myConsent) {
}
