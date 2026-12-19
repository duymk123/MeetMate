package vn.meetmate.meeting.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.dto.response.InternalMeetingResponse;
import vn.meetmate.meeting.dto.response.InternalParticipantResponse;
import vn.meetmate.meeting.dto.response.ViewableMeetingsResponse;
import vn.meetmate.meeting.service.InternalMeetingService;

import java.util.UUID;

/**
 * API nội bộ (docs/api/meeting-service-openapi.yaml, tag Internal). Service gọi thẳng bằng token client_credentials,
 * không qua Gateway. Bên được gọi theo x-allowed-callers, kiểm ở SecurityConfig: service khác nhận 403.
 */
@RestController
@RequestMapping("/internal/meetings")
public class InternalMeetingController {
    private final InternalMeetingService internalService;

    public InternalMeetingController(InternalMeetingService internalService) {
        this.internalService = internalService;
    }

    /**
     * GET /internal/meetings/viewable?teamId=&userId=
     * Mục đích: id các cuộc họp ENDED một người được xem phiên âm trong nhóm (UC-TRANS-03). Bên gọi: ai-service.
     */
    @GetMapping("/viewable")
    public ViewableMeetingsResponse viewable(@RequestParam UUID teamId, @RequestParam UUID userId) {
        return internalService.viewableMeetings(teamId, userId);
    }

    /**
     * GET /internal/meetings/{meetingId}
     * Mục đích: cuộc họp kèm giá trị đã chụp. Bên gọi: ai-service, task-service. Lỗi: 404 NOT_FOUND.
     */
    @GetMapping("/{meetingId}")
    public InternalMeetingResponse meeting(@PathVariable UUID meetingId) {
        return internalService.getMeeting(meetingId);
    }

    /**
     * GET /internal/meetings/{meetingId}/participants/{userId}
     * Mục đích: quyền của một người trong cuộc họp, kể cả REMOVED. Bên gọi: ai-service, focus-service,
     * notification-service. Lỗi: 404 NOT_FOUND, NOT_A_PARTICIPANT.
     */
    @GetMapping("/{meetingId}/participants/{userId}")
    public InternalParticipantResponse participant(@PathVariable UUID meetingId, @PathVariable UUID userId) {
        return internalService.getParticipant(meetingId, userId);
    }
}
