package vn.meetmate.team.dto.request;

import jakarta.validation.constraints.NotNull;
import vn.meetmate.team.common.TeamRole;

/** Vai trò mới của một thành viên (UC-TEAM-04 A2). OWNER bị từ chối: trưởng nhóm đổi qua ownership-transfer. */
public record UpdateMemberRoleRequest(@NotNull TeamRole role) {
}
