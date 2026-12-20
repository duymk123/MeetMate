package vn.meetmate.meeting.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.ImportMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.service.MeetingImportService;

/** Cuộc họp nhập từ file ghi âm (docs/api/meeting-service-openapi.yaml, importMeeting). */
@RestController
@RequestMapping("/api/v1/meetings/imports")
public class MeetingImportController {

    private final MeetingImportService importService;

    public MeetingImportController(MeetingImportService importService) {
        this.importService = importService;
    }

    /**
     * POST /api/v1/meetings/imports
     * Mục đích: tạo cuộc họp IMPORT từ file desktop đã tải lên ai-service (UC-MEET-10 bước 4, 5). Cuộc họp tạo thẳng ở
     * ENDED, không có giám sát, phát meeting.ended để ai-service phiên âm.
     * Quyền: thành viên nhóm; người gọi là chủ trì. Không là thành viên thì 404.
     * Header Idempotency-Key (UUID) tùy chọn: gửi lại cùng key cùng nội dung trả 200; khác nội dung trả 409.
     * Lỗi: 400 VALIDATION_ERROR, CONSENT_REQUIRED, INVITEE_NOT_TEAM_MEMBER; 404 NOT_FOUND;
     * 409 RECORDING_NOT_READY, IDEMPOTENCY_KEY_REUSED; 503 TEAM_SERVICE_UNAVAILABLE, AI_SERVICE_UNAVAILABLE.
     */
    @PostMapping
    public ResponseEntity<MeetingDetailResponse> importMeeting(@AuthenticationPrincipal Actor actor,
                                                               @RequestHeader(value = "Idempotency-Key",
                                                                       required = false) String idempotencyKey,
                                                               @Valid @RequestBody ImportMeetingRequest request) {
        var result = importService.importMeeting(actor, request, idempotencyKey);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.meeting());
    }
}
