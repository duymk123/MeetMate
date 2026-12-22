package vn.meetmate.meeting.controller;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.ConsentRequest;
import vn.meetmate.meeting.dto.request.HeartbeatRequest;
import vn.meetmate.meeting.dto.response.ConsentResponse;
import vn.meetmate.meeting.dto.response.JoinResultResponse;
import vn.meetmate.meeting.dto.response.MeetingTermsResponse;
import vn.meetmate.meeting.dto.response.ParticipantResponse;
import vn.meetmate.meeting.service.ParticipationService;

import java.util.List;
import java.util.UUID;

/**
 * Điều khoản, đồng ý và phòng họp (docs/api/meeting-service-openapi.yaml, tag Participants). Quyền chung: người được
 * mời chưa REMOVED; người khác nhận 404 như cuộc họp không tồn tại.
 */
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}")
public class ParticipantController {
    private final ParticipationService participationService;

    public ParticipantController(ParticipationService participationService) {
        this.participationService = participationService;
    }

    /**
     * GET /api/v1/meetings/{meetingId}/terms
     * Mục đích: Điều khoản ghi âm, giám sát phiên bản hiện tại, sinh từ chính sách cuộc họp, kèm myConsent của người
     * gọi (UC-MEET-04, SCR-10).
     */
    @GetMapping("/terms")
    public MeetingTermsResponse terms(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return participationService.getTerms(actor, meetingId);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/consent
     * Mục đích: Đồng ý termsVersion hiện tại, gồm cả chủ trì (BR-MEET-06). Gửi lặp cùng termsVersion trả 200 với
     * đồng ý cũ.
     * Lỗi: 400 VALIDATION_ERROR; 409 TERMS_OUTDATED (desktop tải lại điều khoản), INVALID_STATE kèm currentStatus.
     */
    @PostMapping("/consent")
    public ConsentResponse consent(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                   @Valid @RequestBody ConsentRequest request) {
        return participationService.consent(actor, meetingId, request.termsVersion());
    }

    /**
     * POST /api/v1/meetings/{meetingId}/join
     * Mục đích: Vào phòng họp, phát participant.joined (UC-MEET-05). Vào lại khi đang JOINED trả 200, không phát lại.
     * Lỗi: 409 CONSENT_REQUIRED, MEETING_NOT_OPEN_YET kèm opensAt, INVALID_STATE kèm currentStatus.
     */
    @PostMapping("/join")
    public JoinResultResponse join(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return participationService.join(actor, meetingId);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/heartbeat
     * Mục đích: Desktop báo còn trong phòng, mỗi heartbeatIntervalSeconds khi JOINED (UC-MEET-05 A4), và gửi
     * ngay khi bật, tắt mic hoặc camera của MeetMate (A6). Không có body thì giữ trạng thái mic, camera đang lưu.
     * Lỗi: 400 VALIDATION_ERROR; 409 INVALID_STATE khi cuộc họp đã kết thúc hoặc người gọi không JOINED.
     */
    @PostMapping("/heartbeat")
    public ResponseEntity<Void> heartbeat(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                          @Valid @RequestBody(required = false) HeartbeatRequest request) {
        participationService.heartbeat(actor, meetingId, request);
        return ResponseEntity.noContent().build();
    }

    /**
     * POST /api/v1/meetings/{meetingId}/leave
     * Mục đích: Rời phòng, phát participant.left lý do LEFT (UC-MEET-05 A3). Gọi khi đã LEFT cũng trả 204.
     */
    @PostMapping("/leave")
    public ResponseEntity<Void> leave(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        participationService.leave(actor, meetingId);
        return ResponseEntity.noContent().build();
    }

    /**
     * GET /api/v1/meetings/{meetingId}/participants
     * Mục đích: Người được mời và trạng thái trong phòng, chủ trì đứng đầu. Không trả trạng thái đồng ý của người
     * khác.
     */
    @GetMapping("/participants")
    public List<ParticipantResponse> participants(@AuthenticationPrincipal Actor actor,
                                                  @PathVariable UUID meetingId) {
        return participationService.listParticipants(actor, meetingId);
    }
}
