package vn.meetmate.notification.controller;

import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.notification.common.Actor;
import vn.meetmate.notification.dto.response.NotificationView;
import vn.meetmate.notification.dto.response.ReadAllResponse;
import vn.meetmate.notification.dto.response.UnreadCountResponse;
import vn.meetmate.notification.service.NotificationService;

import java.time.Instant;
import java.util.UUID;

/** Thông báo trong app (UC-NOTI-01, SCR-18). Danh tính lấy từ JWT, không nhận userId từ client (P4). */
@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {
    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    /** GET /api/v1/notifications. Mục đích: danh sách ở SCR-18, nạp bù sau khi nối lại STOMP (after). */
    @GetMapping
    public Page<NotificationView> list(@AuthenticationPrincipal Actor actor,
                                       @RequestParam(defaultValue = "false") boolean unreadOnly,
                                       @RequestParam(required = false)
                                       @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant after,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return notifications.list(actor.userId(), unreadOnly, after, page, size);
    }

    /** GET /api/v1/notifications/unread-count. Mục đích: số trên chuông và khay hệ thống. */
    @GetMapping("/unread-count")
    public UnreadCountResponse unreadCount(@AuthenticationPrincipal Actor actor) {
        return new UnreadCountResponse(notifications.unreadCount(actor.userId()));
    }

    /** POST /api/v1/notifications/{id}/read. Mục đích: đánh dấu một thông báo đã đọc (UC-NOTI-01 A1). */
    @PostMapping("/{notificationId}/read")
    public ResponseEntity<Void> read(@AuthenticationPrincipal Actor actor, @PathVariable UUID notificationId) {
        notifications.markRead(actor.userId(), notificationId);
        return ResponseEntity.noContent().build();
    }

    /** POST /api/v1/notifications/read-all. Mục đích: đánh dấu tất cả đã đọc. */
    @PostMapping("/read-all")
    public ReadAllResponse readAll(@AuthenticationPrincipal Actor actor) {
        return new ReadAllResponse(notifications.markAllRead(actor.userId()));
    }
}
