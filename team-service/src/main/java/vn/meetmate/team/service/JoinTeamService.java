package vn.meetmate.team.service;

import vn.meetmate.team.common.Actor;
import vn.meetmate.team.dto.response.IncomingInvitation;
import vn.meetmate.team.dto.response.TeamDetail;
import java.util.List;
import java.util.UUID;

public interface JoinTeamService {
    List<IncomingInvitation> incoming(Actor actor);
    TeamDetail accept(Actor actor, UUID invitationId);
    void decline(Actor actor, UUID invitationId);
    TeamDetail joinByCode(Actor actor, String code);
}
