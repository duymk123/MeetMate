package vn.meetmate.team.controller;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.dto.request.UpdateTeamFocusPolicyRequest;
import vn.meetmate.team.dto.request.UpdateTeamSettingsRequest;
import vn.meetmate.team.dto.response.TeamFocusPolicy;
import vn.meetmate.team.dto.response.TeamSettings;
import vn.meetmate.team.service.TeamSettingsService;

import java.util.UUID;

/** SCR-07: chính sách giám sát mặc định (UC-TEAM-06), chế độ LLM và thời gian lưu (UC-TEAM-07). */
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

    @GetMapping("/settings")
    public TeamSettings settings(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId) {
        return settings.settings(teamId, actor.userId());
    }

    @PutMapping("/settings")
    public TeamSettings updateSettings(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId,
                                       @Valid @RequestBody UpdateTeamSettingsRequest request) {
        return settings.updateSettings(teamId, actor.userId(), request);
    }
}
