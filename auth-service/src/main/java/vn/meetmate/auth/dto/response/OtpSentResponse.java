package vn.meetmate.auth.dto.response;

/** OtpSentResponse: OTP còn hiệu lực bao lâu và bao lâu nữa được gửi lại (V01). */
public record OtpSentResponse(long expiresInSeconds, long resendAfterSeconds) {
}
