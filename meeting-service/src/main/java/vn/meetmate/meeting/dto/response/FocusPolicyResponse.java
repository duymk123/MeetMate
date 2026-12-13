package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.FocusLevel;

import java.util.List;

/** FocusPolicy. appExceptions chép từ chính sách nhóm lúc tạo, chỉ đọc. */
public record FocusPolicyResponse(boolean enabled, FocusLevel level, boolean cameraEnabled, List<String> appExceptions) {
}
