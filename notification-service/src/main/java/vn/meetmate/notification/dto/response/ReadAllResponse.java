package vn.meetmate.notification.dto.response;

/** Kết quả POST /api/v1/notifications/read-all: số thông báo vừa chuyển sang đã đọc. */
public record ReadAllResponse(int updated) {
}
