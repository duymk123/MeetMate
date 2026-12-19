package vn.meetmate.notification.dto.response;

import vn.meetmate.notification.common.NotificationType;

import java.time.Instant;
import java.util.UUID;

/**
 * Notification (notification-service-openapi.yaml): dùng cho REST và frame đẩy tới /user/queue/notifications.
 * teamId, meetingId, taskId null khi thông báo không gắn với đối tượng đó.
 */
public record NotificationView(UUID notificationId, NotificationType type, String title, String body, String link,
                               UUID teamId, UUID meetingId, UUID taskId, boolean read, Instant createdAt) {
}
