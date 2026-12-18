package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * RegisterRequest (UC-AUTH-01 bước 6). Họ tên, tên hiển thị bỏ khoảng trắng hai đầu trước khi kiểm; tên hiển thị trống
 * coi như không gửi. Độ dài tối thiểu và chữ, số của mật khẩu kiểm ở service để trả WEAK_PASSWORD (V02).
 */
public record RegisterRequest(@NotBlank @Size(max = 200) String verificationToken,
                              @NotBlank @Size(min = 2, max = 100) String fullName,
                              @Size(min = 2, max = 50) String displayName,
                              @NotNull @Size(max = 128) String password) {
    public RegisterRequest {
        fullName = fullName == null ? null : fullName.strip();
        displayName = displayName == null || displayName.isBlank() ? null : displayName.strip();
    }

    @Override
    public String toString() {
        return "RegisterRequest[]";
    }
}
