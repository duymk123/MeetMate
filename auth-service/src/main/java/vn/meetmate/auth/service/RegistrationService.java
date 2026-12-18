package vn.meetmate.auth.service;

import vn.meetmate.auth.dto.request.OtpVerifyRequest;
import vn.meetmate.auth.dto.request.RegisterRequest;
import vn.meetmate.auth.dto.response.DesktopTokenResponse;
import vn.meetmate.auth.dto.response.OtpSentResponse;
import vn.meetmate.auth.dto.response.VerificationTokenResponse;

/** UC-AUTH-01 Đăng ký tài khoản bằng email và OTP. */
public interface RegistrationService {
    OtpSentResponse requestOtp(String email);

    VerificationTokenResponse verifyOtp(OtpVerifyRequest request);

    DesktopTokenResponse register(RegisterRequest request);
}
