package vn.meetmate.focus.dto.request;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

/**
 * Body của pause, resume, close. at là lúc người dùng bấm, theo đồng hồ máy; server kéo về khoảng từ lần đổi trạng
 * thái gần nhất tới giờ server.
 */
public record AtTimeRequest(@NotNull Instant at) {
}
