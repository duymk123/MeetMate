package vn.meetmate.team.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.team.common.StatsPeriod;
import vn.meetmate.team.dto.response.TeamStatsResponse;
import vn.meetmate.team.service.TeamStatsService;

/** API admin của team-service (tag Admin trong team-service-openapi.yaml). */
@RestController
@RequestMapping("/api/v1/admin/teams")
public class AdminTeamController {
    private final TeamStatsService stats;

    public AdminTeamController(TeamStatsService stats) {
        this.stats = stats;
    }

    /**
     * GET /api/v1/admin/teams/stats?period=7d|30d|90d
     * Mục đích: ô nhóm của tab Thống kê SCR-19 (UC-ADM-05). Quyền: ADMIN (SecurityConfig). Chỉ số đếm.
     * Lỗi: 400 VALIDATION_ERROR (period sai), 403 FORBIDDEN.
     */
    @GetMapping("/stats")
    public TeamStatsResponse stats(@RequestParam(defaultValue = "30d") String period) {
        return stats.stats(StatsPeriod.parse(period));
    }
}
