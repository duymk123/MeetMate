package vn.meetmate.notification.common;

/**
 * Loại thông báo (NotificationType trong notification-service-openapi.yaml, CHECK của notifications.type). Thêm giá
 * trị khi làm use case tương ứng. emailByDefault theo cột "Email mặc định" ở 08-notification.md; người dùng đổi
 * được qua notification_preferences, trừ TEAM_INVITED.
 */
public enum NotificationType {
    TEAM_INVITED(true),
    TEAM_MEMBER_JOINED(false),
    TEAM_MEMBER_REMOVED(true),
    MEETING_SCHEDULED(true),
    /** Chỉ gửi email khi đổi giờ (08-notification.md); tắt email loại này thì không gửi cả khi đổi giờ. */
    MEETING_UPDATED(true),
    MEETING_CANCELLED(true),
    /** Chỉ trong app. */
    MEETING_REMINDER(false),
    MEETING_STARTED(false),
    MINUTES_DRAFT_READY(false),
    PROCESSING_FAILED(false),
    MINUTES_PUBLISHED(true),
    TASKS_SUGGESTED(false),
    /** Cả báo hủy việc cho người phụ trách (UC-TASK-05 A2), loại này chỉ trong app. */
    TASK_ASSIGNED(true),
    TASK_DONE(false),
    TASK_DUE_SOON(true),
    TASK_OVERDUE(true),
    FOCUS_REPORT_READY(false),
    FOCUS_DISPUTE_SUBMITTED(false),
    FOCUS_DISPUTE_RESOLVED(false);

    private final boolean emailByDefault;

    NotificationType(boolean emailByDefault) {
        this.emailByDefault = emailByDefault;
    }

    public boolean emailByDefault() {
        return emailByDefault;
    }
}
