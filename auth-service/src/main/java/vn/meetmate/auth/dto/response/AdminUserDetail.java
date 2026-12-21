package vn.meetmate.auth.dto.response;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * AdminUserDetail (OpenAPI auth-service): AdminUser cộng lastLoginAt (cột user_profiles.last_login_at, ghi khi đăng nhập
 * qua auth-service) và disabledBy. Số nhóm đang tham gia (UC-ADM-01 A2) không có trong hợp đồng nên không trả.
 */
public record AdminUserDetail(UUID userId, String email, String fullName, String displayName, String status,
                              List<String> roles, Instant createdAt, Instant disabledAt, String disabledReason,
                              Instant lastLoginAt, UUID disabledBy) {
}
