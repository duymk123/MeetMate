package vn.meetmate.meeting.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.service.MeetingLifecycleService;

import java.util.UUID;

/**
 * Vòng đời cuộc họp (docs/api/meeting-service-openapi.yaml, tag Lifecycle; hủy nằm ở MeetingController). Quyền:
 * chủ trì. Người không được mời nhận 404, người được mời khác nhận 403.
 */
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}")
public class MeetingLifecycleController {
    private final MeetingLifecycleService lifecycleService;

    public MeetingLifecycleController(MeetingLifecycleService lifecycleService) {
        this.lifecycleService = lifecycleService;
    }

    /**
     * POST /api/v1/meetings/{meetingId}/start
     * Mục đích: Bắt đầu cuộc họp, khóa chính sách, phát meeting.started (UC-MEET-06). Từ 30 phút trước giờ hẹn (V06).
     * Lỗi: 409 INVALID_STATE kèm currentStatus (đã LIVE thì desktop coi như thành công), MEETING_NOT_OPEN_YET kèm
     * opensAt, CONSENT_REQUIRED, HOST_NOT_JOINED.
     */
    @PostMapping("/start")
    public MeetingDetailResponse start(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return lifecycleService.start(actor, meetingId);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/pause
     * Mục đích: Tạm dừng ghi âm, LIVE sang PAUSED, phát meeting.paused (UC-MEET-07). Lỗi: 409 INVALID_STATE.
     */
    @PostMapping("/pause")
    public MeetingDetailResponse pause(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return lifecycleService.pause(actor, meetingId);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/resume
     * Mục đích: Tiếp tục ghi âm, PAUSED sang LIVE, phát meeting.resumed (UC-MEET-07). Lỗi: 409 INVALID_STATE.
     */
    @PostMapping("/resume")
    public MeetingDetailResponse resume(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return lifecycleService.resume(actor, meetingId);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/end
     * Mục đích: Kết thúc cuộc họp, phát meeting.ended (UC-MEET-09). Gọi lặp khi đã ENDED trả 200 với trạng thái
     * hiện tại. Lỗi: 409 INVALID_STATE khi cuộc họp chưa bắt đầu hoặc đã hủy.
     */
    @PostMapping("/end")
    public MeetingDetailResponse end(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return lifecycleService.end(actor, meetingId);
    }
}
