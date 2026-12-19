package vn.meetmate.notification.service.impl;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.notification.common.ErrorCode;
import vn.meetmate.notification.dto.response.NotificationView;
import vn.meetmate.notification.exception.BusinessException;
import vn.meetmate.notification.repository.NotificationQueries;
import vn.meetmate.notification.service.NotificationService;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class NotificationServiceImpl implements NotificationService {
    /** OpenAPI listNotifications: size 1 đến 100. */
    static final int MAX_PAGE_SIZE = 100;

    private final NotificationQueries notifications;
    private final Clock clock;

    public NotificationServiceImpl(NotificationQueries notifications, Clock clock) {
        this.notifications = notifications;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public Page<NotificationView> list(UUID userId, boolean unreadOnly, Instant after, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "page phải từ 0, size từ 1 đến 100");
        }
        Instant now = clock.instant();
        long total = notifications.count(userId, unreadOnly, after, now);
        long offset = (long) page * size;
        List<NotificationView> content = offset >= total ? List.of()
                : notifications.page(userId, unreadOnly, after, now, (int) offset, size);
        return new PageImpl<>(content, PageRequest.of(page, size), total);
    }

    @Override
    @Transactional(readOnly = true)
    public long unreadCount(UUID userId) {
        return notifications.count(userId, true, null, clock.instant());
    }

    @Override
    @Transactional
    public void markRead(UUID userId, UUID notificationId) {
        Instant now = clock.instant();
        if (notifications.markRead(notificationId, userId, now) == 0 && !notifications.exists(notificationId, userId, now)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "Không tìm thấy thông báo");
        }
    }

    @Override
    @Transactional
    public int markAllRead(UUID userId) {
        return notifications.markAllRead(userId, clock.instant());
    }
}
