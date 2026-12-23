package vn.meetmate.meeting.controller;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.response.CallTokenResponse;
import vn.meetmate.meeting.service.CallService;

import java.util.UUID;

/** Cuộc gọi video trong MeetMate (docs/api/meeting-service-openapi.yaml, tag Participants). */
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}")
public class CallController {
    private final CallService callService;

    public CallController(CallService callService) {
        this.callService = callService;
    }

    /**
     * POST /api/v1/meetings/{meetingId}/call-token
     * Mục đích: Cấp vé vào phòng gọi LiveKit cho người đang JOINED của cuộc họp IN_APP (UC-MEET-05 A7).
     * Lỗi: 404 NOT_FOUND; 409 INVALID_STATE, CONSENT_REQUIRED; 503 CALL_SERVICE_UNAVAILABLE khi server chưa có khóa.
     */
    @PostMapping("/call-token")
    public ResponseEntity<CallTokenResponse> callToken(@AuthenticationPrincipal Actor actor,
                                                       @PathVariable UUID meetingId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(callService.issueToken(actor, meetingId));
    }
}
