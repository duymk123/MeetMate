package vn.meetmate.team.service;

import vn.meetmate.team.dto.request.UpdateTeamFocusPolicyRequest;
import vn.meetmate.team.dto.response.TeamFocusPolicy;

import java.util.UUID;

/** Cài đặt nhóm ở SCR-07. Xem: thành viên nhóm. Sửa: OWNER (BR-TEAM-04). Chỉ áp dụng cho cuộc họp tạo sau (BR-TEAM-06). */
public interface TeamSettingsService {
    TeamFocusPolicy focusPolicy(UUID teamId, UUID viewer);

    TeamFocusPolicy updateFocusPolicy(UUID teamId, UUID actor, UpdateTeamFocusPolicyRequest request);
}
