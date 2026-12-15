package vn.meetmate.team.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.dto.response.*;
import vn.meetmate.team.service.JoinTeamService;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class JoinTeamController {
    public record JoinRequest(@NotNull @Pattern(regexp = "[A-Z0-9]{8}") String code) {}

    private final JoinTeamService service;
    public JoinTeamController(JoinTeamService service) { this.service = service; }

    @GetMapping("/team-invitations/me")
    public List<IncomingInvitation> incoming(@AuthenticationPrincipal Actor actor) { return service.incoming(actor); }

    @PostMapping("/team-invitations/{id}/accept")
    public TeamDetail accept(@AuthenticationPrincipal Actor actor, @PathVariable UUID id) {
        return service.accept(actor, id);
    }

    @PostMapping("/team-invitations/{id}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@AuthenticationPrincipal Actor actor, @PathVariable UUID id) { service.decline(actor, id); }

    @PostMapping("/teams/join")
    public TeamDetail join(@AuthenticationPrincipal Actor actor, @Valid @RequestBody JoinRequest request) {
        return service.joinByCode(actor, request.code());
    }
}
