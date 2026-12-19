package vn.meetmate.auth.dto.response;

import java.util.UUID;

/** UserSummary (OpenAPI auth-service): hồ sơ rút gọn cho service khác. avatarUrl là URL ký tạm, null khi chưa có ảnh. */
public record UserSummary(UUID userId, String email, String fullName, String displayName, String avatarUrl,
                          String status) {
}
