package vn.meetmate.notification.common;

/**
 * Loại thông báo (NotificationType trong notification-service-openapi.yaml, CHECK của notifications.type). Thêm giá
 * trị khi làm use case tương ứng. emailByDefault theo cột "Email mặc định" ở 08-notification.md; người dùng đổi
 * được qua notification_preferences, trừ TEAM_INVITED.
 */
public enum NotificationType {
    TEAM_INVITED(true),
    TEAM_MEMBER_JOINED(false),
    TEAM_MEMBER_REMOVED(true);

    private final boolean emailByDefault;

    NotificationType(boolean emailByDefault) {
        this.emailByDefault = emailByDefault;
    }

    public boolean emailByDefault() {
        return emailByDefault;
    }
}
