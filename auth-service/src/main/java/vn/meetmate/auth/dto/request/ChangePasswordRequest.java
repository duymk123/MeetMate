package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** ChangePasswordRequest (UC-AUTH-05 A1). Mật khẩu chỉ chuyển tiếp tới Keycloak, không lưu, không log (BR-AUTH-01). */
public record ChangePasswordRequest(@NotBlank @Size(max = 128) String currentPassword,
                                    @NotNull @Size(max = 128) String newPassword) {
    @Override
    public String toString() {
        return "ChangePasswordRequest[]";
    }
}
