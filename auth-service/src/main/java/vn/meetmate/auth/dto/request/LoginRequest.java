package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** LoginRequest (UC-AUTH-02). Mật khẩu chỉ chuyển tiếp tới Keycloak, không lưu, không log (BR-AUTH-01). */
public record LoginRequest(@NotBlank @Email @Size(max = 254) String email,
                           @NotBlank @Size(max = 128) String password) {
    @Override
    public String toString() {
        return "LoginRequest[]";
    }
}
