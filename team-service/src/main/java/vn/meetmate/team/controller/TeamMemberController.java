package vn.meetmate.team.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.dto.request.UpdateMemberRoleRequest;
import vn.meetmate.team.dto.response.TeamDetail;
import vn.meetmate.team.dto.response.TeamMember;
import vn.meetmate.team.service.TeamMemberService;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teams/{teamId}")
public class TeamMemberController {
    public record TransferRequest(@NotNull UUID newOwnerId) {}

    private final TeamMemberService members;
    public TeamMemberController(TeamMemberService members) { this.members = members; }

    @GetMapping("/members")
    public List<TeamMember> list(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId) {
        return members.list(teamId, actor.userId());
    }

    @DeleteMapping("/members/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId, @PathVariable UUID userId) {
        members.remove(teamId, actor.userId(), userId);
    }

    @PutMapping("/members/{userId}/role")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeRole(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId, @PathVariable UUID userId,
                           @Valid @RequestBody UpdateMemberRoleRequest body) {
        members.changeRole(teamId, actor.userId(), userId, body.role());
    }

    /** UC-TEAM-05: thành viên tự rời nhóm, phát team.member-removed lý do LEFT. */
    @PostMapping("/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId) {
        members.leave(teamId, actor.userId());
    }

    @PostMapping("/ownership-transfer")
    public TeamDetail transfer(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId,
                               @Valid @RequestBody TransferRequest body) {
        return members.transfer(teamId, actor.userId(), body.newOwnerId());
    }
}
