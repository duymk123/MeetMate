package vn.meetmate.auth.common;

import java.util.UUID;

/**
 * Người dùng đã xác thực, tạo từ JWT đã xác minh. userId là sub của Keycloak. email chỉ có khi token báo
 * email_verified = true. sessionId là phiên Keycloak của token (claim sid), dùng để giữ phiên hiện tại khi đổi mật
 * khẩu (UC-AUTH-05 A1); null khi token không có. Không bao giờ nhận từ body hay header.
 */
public record Actor(UUID userId, BusinessRole role, String email, String sessionId) {
    public Actor(UUID userId, BusinessRole role, String email) {
        this(userId, role, email, null);
    }
}
