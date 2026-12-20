package vn.meetmate.meeting.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.StatsPeriod;
import vn.meetmate.meeting.dto.response.MeetingStatsResponse;
import vn.meetmate.meeting.service.MeetingStatsService;

/** API admin của meeting-service (docs/api/meeting-service-openapi.yaml, tag Admin). */
@RestController
@RequestMapping("/api/v1/admin/meetings")
public class AdminMeetingController {

    private final MeetingStatsService stats;

    public AdminMeetingController(MeetingStatsService stats) {
        this.stats = stats;
    }

    /**
     * GET /api/v1/admin/meetings/stats?period=7d|30d|90d
     * Mục đích: ô cuộc họp của tab Thống kê SCR-19 (UC-ADM-05). Quyền: ADMIN (SecurityConfig). Chỉ số đếm.
     * Lỗi: 400 VALIDATION_ERROR (period sai), 403 FORBIDDEN.
     */
    @GetMapping("/stats")
    public MeetingStatsResponse stats(@RequestParam(defaultValue = "30d") String period) {
        return stats.stats(StatsPeriod.parse(period));
    }
}
