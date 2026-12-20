package vn.meetmate.notification.service;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import vn.meetmate.notification.dto.response.NotificationView;
import vn.meetmate.notification.repository.NotificationQueries;
import vn.meetmate.notification.repository.NotificationQueries.NewNotification;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Mọi thông báo trong app đi qua đây: ghi notifications trong transaction của người gọi rồi phát
 * {@link NotificationCreated}. RealtimePusher đẩy tới /user/queue/notifications sau khi commit (README DB notification:
 * đẩy STOMP sau commit), nên rollback thì desktop không nhận thông báo không tồn tại.
 */
@Component
public class NotificationWriter {
    /** Sự kiện nội bộ trong JVM, không phải Kafka. */
    public record NotificationCreated(UUID userId, NotificationView notification) {}

    private final NotificationQueries notifications;
    private final ApplicationEventPublisher events;

    public NotificationWriter(NotificationQueries notifications, ApplicationEventPublisher events) {
        this.notifications = notifications;
        this.events = events;
    }

    /** @return id của thông báo mới */
    public UUID create(NewNotification notification, Instant at) {
        UUID id = notifications.insert(notification, at);
        publish(id, notification, at);
        return id;
    }

    /** Bỏ qua khi message này đã sinh thông báo cùng loại cho người này. */
    public Optional<UUID> createIfAbsent(NewNotification notification, Instant at) {
        Optional<UUID> id = notifications.insertIfAbsent(notification, at);
        id.ifPresent(created -> publish(created, notification, at));
        return id;
    }

    private void publish(UUID id, NewNotification notification, Instant at) {
        events.publishEvent(new NotificationCreated(notification.userId(), new NotificationView(id,
                notification.type(), notification.title(), notification.body(), notification.link(),
                notification.teamId(), notification.meetingId(), notification.taskId(), false, at)));
    }
}
