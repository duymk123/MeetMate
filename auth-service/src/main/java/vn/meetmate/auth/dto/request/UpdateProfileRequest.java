package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * UpdateProfileRequest (UC-AUTH-05 bước 3). Trường không gửi thì giữ nguyên. Bỏ khoảng trắng hai đầu trước khi kiểm.
 * version là version của hồ sơ desktop đang hiện (khóa lạc quan, E2).
 */
public record UpdateProfileRequest(@Size(min = 2, max = 100) String fullName,
                                   @Size(min = 2, max = 50) String displayName,
                                   @NotNull Long version) {
    public UpdateProfileRequest {
        fullName = fullName == null ? null : fullName.strip();
        displayName = displayName == null ? null : displayName.strip();
    }
}
