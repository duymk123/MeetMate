package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** OtpVerifyRequest. OTP không được log (P13). */
public record OtpVerifyRequest(@NotBlank @Email @Size(max = 254) String email,
                               @NotBlank @Pattern(regexp = "^[0-9]{6}$") String otp) {
    @Override
    public String toString() {
        return "OtpVerifyRequest[]";
    }
}
