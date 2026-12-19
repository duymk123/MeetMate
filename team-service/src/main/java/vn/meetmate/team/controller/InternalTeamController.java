package vn.meetmate.team.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.team.common.ErrorResponse;
import vn.meetmate.team.dto.response.InternalMember;
import vn.meetmate.team.dto.response.MeetingDefaults;
import vn.meetmate.team.service.InternalTeamService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * REST nội bộ (NEN-TEAM-01). Bên gọi theo x-allowed-callers, luật ở SecurityConfig. Nhóm không tồn tại trả
 * NOT_FOUND (404).
 */
@RestController
@RequestMapping("/internal/teams/{teamId}")
public class InternalTeamController {
    private final InternalTeamService teams;

    public InternalTeamController(InternalTeamService teams) {
        this.teams = teams;
    }

    /** GET /internal/teams/{teamId}/members. Mục đích: danh sách thành viên kèm tên hiển thị, email. */
    @GetMapping("/members")
    public List<InternalMember> members(@PathVariable UUID teamId) {
        return teams.members(teamId);
    }

    /**
     * GET /internal/teams/{teamId}/members/{userId}. Mục đích: kiểm một người có là thành viên, vai trò gì. Không
     * phải thành viên thì NOT_A_TEAM_MEMBER với HTTP 404 theo OpenAPI; mã này ở API người dùng là 400 nên trả tại đây.
     */
    @GetMapping("/members/{userId}")
    public ResponseEntity<?> member(@PathVariable UUID teamId, @PathVariable UUID userId,
                                    HttpServletRequest request) {
        return teams.member(teamId, userId).<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ErrorResponse(
                        "NOT_A_TEAM_MEMBER", "Người này không phải thành viên nhóm", Instant.now(),
                        request.getRequestURI())));
    }

    /** GET /internal/teams/{teamId}/meeting-defaults. Mục đích: giá trị chụp vào cuộc họp lúc tạo (BR-MEET-03). */
    @GetMapping("/meeting-defaults")
    public MeetingDefaults meetingDefaults(@PathVariable UUID teamId) {
        return teams.meetingDefaults(teamId);
    }
}
