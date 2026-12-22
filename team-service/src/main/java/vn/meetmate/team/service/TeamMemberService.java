package vn.meetmate.team.service;

import vn.meetmate.team.common.TeamRole;
import vn.meetmate.team.dto.response.TeamDetail;
import vn.meetmate.team.dto.response.TeamMember;

import java.util.List;
import java.util.UUID;

public interface TeamMemberService {
    List<TeamMember> list(UUID teamId, UUID viewer);
    void remove(UUID teamId, UUID actor, UUID target);
    void leave(UUID teamId, UUID actor);
    /** UC-TEAM-04 A2: trưởng nhóm gán DEPUTY, SECRETARY hoặc MEMBER cho một người khác. */
    void changeRole(UUID teamId, UUID actor, UUID target, TeamRole role);
    TeamDetail transfer(UUID teamId, UUID actor, UUID target);
}
