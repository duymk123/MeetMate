package vn.meetmate.team.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.dto.request.UpdateTeamFocusPolicyRequest;
import vn.meetmate.team.dto.response.TeamFocusPolicy;
import vn.meetmate.team.service.TeamSettingsService;

import java.util.UUID;

/** SCR-07: chính sách giám sát mặc định (UC-TEAM-06). */
@RestController
@RequestMapping("/api/v1/teams/{teamId}")
public class TeamSettingsController {
    private final TeamSettingsService settings;

    public TeamSettingsController(TeamSettingsService settings) {
        this.settings = settings;
    }

    @GetMapping("/focus-policy")
    public TeamFocusPolicy focusPolicy(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId) {
        return settings.focusPolicy(teamId, actor.userId());
    }

    @PutMapping("/focus-policy")
    public TeamFocusPolicy updateFocusPolicy(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId,
                                             @Valid @RequestBody UpdateTeamFocusPolicyRequest request) {
        return settings.updateFocusPolicy(teamId, actor.userId(), request);
    }
}
