package vn.meetmate.auth.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** UserProfile (OpenAPI auth-service). avatarUrl là URL ký tạm, null khi chưa có ảnh. roles lấy theo JWT. */
public record UserProfile(UUID userId, String email, String fullName, String displayName, String avatarUrl,
                          List<String> roles, Instant createdAt, long version) {
}
