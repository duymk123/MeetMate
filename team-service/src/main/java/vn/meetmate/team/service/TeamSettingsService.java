package vn.meetmate.team.service;

import vn.meetmate.team.dto.request.UpdateTeamFocusPolicyRequest;
import vn.meetmate.team.dto.request.UpdateTeamSettingsRequest;
import vn.meetmate.team.dto.response.TeamFocusPolicy;
import vn.meetmate.team.dto.response.TeamSettings;

import java.util.UUID;

/** Cài đặt nhóm ở SCR-07. Xem: thành viên nhóm. Sửa: OWNER, DEPUTY (BR-TEAM-04). Chỉ áp dụng cho cuộc họp tạo sau (BR-TEAM-06). */
public interface TeamSettingsService {
    TeamFocusPolicy focusPolicy(UUID teamId, UUID viewer);

    TeamFocusPolicy updateFocusPolicy(UUID teamId, UUID actor, UpdateTeamFocusPolicyRequest request);

    TeamSettings settings(UUID teamId, UUID viewer);

    TeamSettings updateSettings(UUID teamId, UUID actor, UpdateTeamSettingsRequest request);
}
