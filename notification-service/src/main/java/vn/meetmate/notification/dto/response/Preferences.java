package vn.meetmate.notification.dto.response;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import vn.meetmate.notification.common.NotificationType;

import java.util.List;

/**
 * Preferences (notification-service-openapi.yaml), dùng cho cả request PUT và response. Response luôn đủ mọi loại theo
 * thứ tự của NotificationType; request chỉ cần các loại muốn đổi.
 */
public record Preferences(@NotNull @Size(max = 100) List<@NotNull @Valid Item> items) {

    /** osNotification: hiện thông báo của Windows (desktop đọc để quyết định, UC-NOTI-01 bước 4). */
    public record Item(@NotNull NotificationType type, @NotNull Boolean email, @NotNull Boolean osNotification) {
    }
}
