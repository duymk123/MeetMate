package vn.meetmate.team.service;

import vn.meetmate.team.dto.response.TeamDetail;
import vn.meetmate.team.dto.response.TeamMember;

import java.util.List;
import java.util.UUID;

public interface TeamMemberService {
    List<TeamMember> list(UUID teamId, UUID viewer);
    void remove(UUID teamId, UUID actor, UUID target);
    void leave(UUID teamId, UUID actor);
    TeamDetail transfer(UUID teamId, UUID actor, UUID target);
}
