package vn.meetmate.focus.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.response.LiveStatusResponse;
import vn.meetmate.focus.dto.response.MeetingFocusReport;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;
import vn.meetmate.focus.service.FocusReportService;

import java.util.UUID;

/**
 * Phần chủ trì xem (tag Reports của docs/api/focus-service-openapi.yaml). Quyền chung: chủ trì; người từng được giám
 * sát trong cuộc họp nhận 403, người ngoài nhận 404. Cuộc họp tắt giám sát trả 404.
 */
@RestController
@RequestMapping("/api/v1/focus/meetings/{meetingId}")
public class FocusReportController {
    private final FocusReportService service;

    public FocusReportController(FocusReportService service) {
        this.service = service;
    }

    /**
     * GET /api/v1/focus/meetings/{meetingId}/live-status
     * Mục đích: Số người đang mất tập trung và số người đang được giám sát, không có tên (UC-FOCUS-04 bước 5).
     * Lỗi: 403 FORBIDDEN; 404 NOT_FOUND.
     */
    @GetMapping("/live-status")
    public LiveStatusResponse liveStatus(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return service.liveStatus(actor, meetingId);
    }

    /**
     * GET /api/v1/focus/meetings/{meetingId}/report
     * Mục đích: Báo cáo tập trung của cả cuộc họp (UC-FOCUS-05 bước 5).
     * Lỗi: 403 FORBIDDEN; 404 NOT_FOUND; 409 REPORT_NOT_READY; 410 FOCUS_REPORT_EXPIRED kèm anonymousSummary.
     */
    @GetMapping("/report")
    public MeetingFocusReport report(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return service.report(actor, meetingId);
    }

    /**
     * GET /api/v1/focus/meetings/{meetingId}/report/participants/{userId}
     * Mục đích: Chi tiết cảnh báo và giải trình của một người (UC-FOCUS-05 A1).
     * Lỗi: 403 FORBIDDEN; 404 NOT_FOUND; 409 REPORT_NOT_READY; 410 FOCUS_REPORT_EXPIRED.
     */
    @GetMapping("/report/participants/{userId}")
    public ParticipantFocusDetail participant(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                              @PathVariable UUID userId) {
        return service.participant(actor, meetingId, userId);
    }
}
