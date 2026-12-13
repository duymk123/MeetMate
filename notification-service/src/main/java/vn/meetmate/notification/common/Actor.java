package vn.meetmate.notification.common;

import java.util.UUID;

/**
 * Người dùng đã xác thực, tạo từ JWT đã xác minh. userId là sub của Keycloak. email chỉ có khi token báo
 * email_verified = true. Không bao giờ nhận từ body hay header.
 */
public record Actor(UUID userId, BusinessRole role, String email) {
}
