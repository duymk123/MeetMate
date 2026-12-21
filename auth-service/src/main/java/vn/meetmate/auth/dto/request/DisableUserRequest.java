package vn.meetmate.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** DisableUserRequest (OpenAPI auth-service): lý do khóa bắt buộc, tối đa 500 ký tự (UC-ADM-01 bước 2). */
public record DisableUserRequest(@NotBlank @Size(max = 500) String reason) {
}
