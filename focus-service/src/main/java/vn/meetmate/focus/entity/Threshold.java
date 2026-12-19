package vn.meetmate.focus.entity;

/**
 * Ngưỡng của một tín hiệu, dạng lưu trong focus_settings.levels và meeting_focus_policies.thresholds.
 *
 * @param nudgeAfterSeconds tín hiệu kéo dài bấy nhiêu giây thì nhắc riêng
 * @param warnAfterSeconds  sau lời nhắc thêm bấy nhiêu giây thì gửi cảnh báo
 */
public record Threshold(int nudgeAfterSeconds, int warnAfterSeconds) {
}
