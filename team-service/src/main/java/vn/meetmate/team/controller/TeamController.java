package vn.meetmate.team.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import vn.meetmate.team.common.Actor;
import vn.meetmate.team.dto.request.CreateTeamRequest;
import vn.meetmate.team.dto.response.TeamDetail;
import vn.meetmate.team.dto.response.TeamSummary;
import vn.meetmate.team.service.TeamService;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/teams")
public class TeamController {
    private final TeamService service;
    public TeamController(TeamService service) {
        this.service = service;
    }

    /** UC-TEAM-01: tạo nhóm trả 201, gửi lại cùng khóa và nội dung trả 200. */
    @PostMapping
    public ResponseEntity<TeamDetail> create(@AuthenticationPrincipal Actor actor,
            @RequestHeader(name = "Idempotency-Key", required = false)
            @Pattern(regexp = "(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}") String key,
            @Valid @RequestBody CreateTeamRequest request) {
        var result = service.create(actor.userId(), key == null ? null : UUID.fromString(key), request);
        return ResponseEntity.status(result.created() ? 201 : 200).body(result.team());
    }

    /** Chỉ các nhóm người gọi đang tham gia, sắp theo tên. */
    @GetMapping
    public List<TeamSummary> list(@AuthenticationPrincipal Actor actor) {
        return service.list(actor.userId());
    }

    /** SCR-06: nhóm vắng mặt hoặc người gọi ngoài nhóm đều nhận 404. */
    @GetMapping("/{teamId}")
    public TeamDetail detail(@AuthenticationPrincipal Actor actor, @PathVariable UUID teamId) {
        return service.detail(actor.userId(), teamId);
    }
}
