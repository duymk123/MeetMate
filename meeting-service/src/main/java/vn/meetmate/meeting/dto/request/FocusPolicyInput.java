package vn.meetmate.meeting.dto.request;

import vn.meetmate.meeting.common.FocusLevel;

/** FocusPolicyInput (UC-FOCUS-01). Trường bỏ trống lấy theo chính sách nhóm; camera mặc định tắt. */
public record FocusPolicyInput(Boolean enabled, FocusLevel level, Boolean cameraEnabled) {
}
