package vn.meetmate.team.service;

import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.dto.response.TeamDetail;
import vn.meetmate.team.dto.response.TeamSummary;
import java.util.List;
import java.util.UUID;

public interface TeamService {
    record CreateResult(TeamDetail team, boolean created) {}
    CreateResult create(UUID user, UUID key, CreateTeamRequest request);
    List<TeamSummary> list(UUID user);
    TeamDetail detail(UUID user, UUID teamId);
}
