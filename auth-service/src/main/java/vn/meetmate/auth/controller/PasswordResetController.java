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
import vn.meetmate.auth.dto.request.ResetPasswordRequest;
import vn.meetmate.auth.dto.response.OtpSentResponse;
import vn.meetmate.auth.dto.response.ResetTokenResponse;
import vn.meetmate.auth.service.PasswordResetService;

/** Quên và đặt lại mật khẩu (UC-AUTH-04). Không cần JWT. */
@RestController
@RequestMapping("/api/v1/auth/password")
public class PasswordResetController {
    private final PasswordResetService passwords;

    public PasswordResetController(PasswordResetService passwords) {
        this.passwords = passwords;
    }

    /** POST /api/v1/auth/password/forgot. Mục đích: gửi OTP đặt lại mật khẩu; luôn 202 (BR-AUTH-05). */
    @PostMapping("/forgot")
    public ResponseEntity<OtpSentResponse> forgot(@Valid @RequestBody EmailRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(passwords.requestOtp(request.email()));
    }

    /** POST /api/v1/auth/password/verify. Mục đích: kiểm OTP, nhận resetToken. */
    @PostMapping("/verify")
    public ResponseEntity<ResetTokenResponse> verify(@Valid @RequestBody OtpVerifyRequest request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(passwords.verifyOtp(request));
    }

    /** POST /api/v1/auth/password/reset. Mục đích: đặt mật khẩu mới, thu hồi mọi phiên. */
    @PostMapping("/reset")
    public ResponseEntity<Void> reset(@Valid @RequestBody ResetPasswordRequest request) {
        passwords.reset(request);
        return ResponseEntity.noContent().build();
    }
}
