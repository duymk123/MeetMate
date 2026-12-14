package vn.meetmate.team.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.dto.request.InviteByEmailRequest;
import vn.meetmate.team.dto.response.*;
import vn.meetmate.team.entity.InvitationStatus;
import vn.meetmate.team.service.InvitationService;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teams/{teamId}")
public class InvitationController {
    private final InvitationService service;
    public InvitationController(InvitationService service) { this.service = service; }

    @GetMapping("/invitations")
    public List<InvitationView> list(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId,
                                     @RequestParam(required = false) InvitationStatus status) {
        return service.list(teamId, actor.userId(), status);
    }

    @PostMapping("/invitations")
    public InviteBatchResult invite(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId,
                                   @Valid @RequestBody InviteByEmailRequest body) {
        return service.invite(teamId, actor.userId(), body.emails());
    }

    @PostMapping("/invitations/{invitationId}/revoke")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId, @PathVariable UUID invitationId) {
        service.revoke(teamId, actor.userId(), invitationId);
    }

    @PostMapping("/invitations/{invitationId}/resend")
    public InvitationView resend(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId,
                                 @PathVariable UUID invitationId) {
        return service.resend(teamId, actor.userId(), invitationId);
    }

    @PostMapping("/invite-code")
    public InviteCode generateCode(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId) {
        return service.generateCode(teamId, actor.userId());
    }

    @DeleteMapping("/invite-code")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void disableCode(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId) {
        service.disableCode(teamId, actor.userId());
    }
}
