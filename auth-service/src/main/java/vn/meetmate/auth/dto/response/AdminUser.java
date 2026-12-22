package vn.meetmate.auth.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** AdminUser (OpenAPI auth-service): một dòng ở tab Người dùng SCR-19. roles lấy từ Keycloak. */
public record AdminUser(UUID userId, String email, String fullName, String displayName, String status,
                        List<String> roles, Instant createdAt, Instant disabledAt, String disabledReason) {
}
