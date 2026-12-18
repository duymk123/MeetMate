package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** ResetPasswordRequest (UC-AUTH-04 bước 6). Độ dài tối thiểu và chữ, số kiểm ở service để trả WEAK_PASSWORD (V02). */
public record ResetPasswordRequest(@NotBlank @Size(max = 200) String resetToken,
                                   @NotNull @Size(max = 128) String newPassword) {
    @Override
    public String toString() {
        return "ResetPasswordRequest[]";
    }
}
