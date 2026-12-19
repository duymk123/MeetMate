package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** EmailRequest: gửi OTP đăng ký (UC-AUTH-01) hoặc đặt lại mật khẩu (UC-AUTH-04). */
public record EmailRequest(@NotBlank @Email @Size(max = 254) String email) {
}
