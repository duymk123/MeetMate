package vn.meetmate.auth.service;

import vn.meetmate.auth.dto.request.OtpVerifyRequest;
import vn.meetmate.auth.dto.request.ResetPasswordRequest;
import vn.meetmate.auth.dto.response.OtpSentResponse;
import vn.meetmate.auth.dto.response.ResetTokenResponse;

/** UC-AUTH-04 Quên và đặt lại mật khẩu. */
public interface PasswordResetService {
    OtpSentResponse requestOtp(String email);

    ResetTokenResponse verifyOtp(OtpVerifyRequest request);

    void reset(ResetPasswordRequest request);
}
