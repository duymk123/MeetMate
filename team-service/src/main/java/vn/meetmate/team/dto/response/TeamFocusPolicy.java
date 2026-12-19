package vn.meetmate.team.dto.response;

import java.util.List;

/** Chính sách giám sát mặc định của nhóm (UC-TEAM-06), appExceptions là khóa danh mục của focus-service. */
public record TeamFocusPolicy(boolean focusEnabledByDefault, boolean cameraAllowed, String defaultLevel,
                              List<String> appExceptions, long version) {
}
