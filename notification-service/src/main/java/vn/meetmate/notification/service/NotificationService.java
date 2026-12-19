package vn.meetmate.notification.service;

import org.springframework.data.domain.Page;
import vn.meetmate.notification.dto.response.NotificationView;

import java.time.Instant;
import java.util.UUID;

/** Thông báo trong app của người dùng (UC-NOTI-01). Chỉ thấy thông báo của chính mình, còn hạn (V16). */
public interface NotificationService {

    /**
     * @param after chỉ lấy thông báo tạo sau thời điểm này, dùng khi nối lại STOMP; null là không lọc
     * @throws vn.meetmate.notification.exception.BusinessException VALIDATION_ERROR khi page âm hoặc size ngoài 1..100
     */
    Page<NotificationView> list(UUID userId, boolean unreadOnly, Instant after, int page, int size);

    long unreadCount(UUID userId);

    /**
     * Đánh dấu đã đọc; gọi lại với thông báo đã đọc vẫn thành công.
     * @throws vn.meetmate.notification.exception.BusinessException NOT_FOUND khi không có hoặc là của người khác
     */
    void markRead(UUID userId, UUID notificationId);

    /** @return số thông báo vừa chuyển sang đã đọc */
    int markAllRead(UUID userId);
}
