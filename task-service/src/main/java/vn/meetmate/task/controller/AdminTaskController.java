package vn.meetmate.task.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.task.common.StatsPeriod;
import vn.meetmate.task.dto.response.TaskStatsResponse;
import vn.meetmate.task.service.TaskStatsService;

/** API admin của task-service (docs/api/task-service-openapi.yaml, tag Admin). */
@RestController
@RequestMapping("/api/v1/admin/tasks")
public class AdminTaskController {

    private final TaskStatsService stats;

    public AdminTaskController(TaskStatsService stats) {
        this.stats = stats;
    }

    /**
     * GET /api/v1/admin/tasks/stats?period=7d|30d|90d
     * Mục đích: ô công việc của tab Thống kê SCR-19 (UC-ADM-05). Quyền: ADMIN (SecurityConfig). Chỉ số đếm.
     * Lỗi: 400 VALIDATION_ERROR (period sai), 403 FORBIDDEN.
     */
    @GetMapping("/stats")
    public TaskStatsResponse stats(@RequestParam(defaultValue = "30d") String period) {
        return stats.stats(StatsPeriod.parse(period));
    }
}
