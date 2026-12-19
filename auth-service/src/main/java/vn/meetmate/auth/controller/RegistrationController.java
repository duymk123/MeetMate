package vn.meetmate.auth.controller;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.auth.dto.request.EmailRequest;
import vn.meetmate.auth.dto.request.OtpVerifyRequest;
import vn.meetmate.auth.dto.request.RegisterRequest;
import vn.meetmate.auth.dto.response.DesktopTokenResponse;
import vn.meetmate.auth.dto.response.OtpSentResponse;
import vn.meetmate.auth.dto.response.VerificationTokenResponse;
import vn.meetmate.auth.service.RegistrationService;

/** Đăng ký bằng email và OTP (UC-AUTH-01). Không cần JWT. */
@RestController
@RequestMapping("/api/v1/auth/register")
public class RegistrationController {
    private final RegistrationService registration;

    public RegistrationController(RegistrationService registration) {
        this.registration = registration;
    }

    /** POST /api/v1/auth/register/otp. Mục đích: gửi OTP xác minh email. */
    @PostMapping("/otp")
    public ResponseEntity<OtpSentResponse> requestOtp(@Valid @RequestBody EmailRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(registration.requestOtp(request.email()));
    }

    /** POST /api/v1/auth/register/verify. Mục đích: kiểm OTP, nhận verificationToken. */
    @PostMapping("/verify")
    public ResponseEntity<VerificationTokenResponse> verify(@Valid @RequestBody OtpVerifyRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(registration.verifyOtp(request));
    }

    /** POST /api/v1/auth/register. Mục đích: tạo tài khoản và đăng nhập luôn. */
    @PostMapping
    public ResponseEntity<DesktopTokenResponse> register(@Valid @RequestBody RegisterRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(registration.register(request));
    }
}
