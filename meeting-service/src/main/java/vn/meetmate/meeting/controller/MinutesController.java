package vn.meetmate.meeting.controller;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.PublishMinutesRequest;
import vn.meetmate.meeting.dto.request.RegenerateMinutesRequest;
import vn.meetmate.meeting.dto.request.SaveMinutesRequest;
import vn.meetmate.meeting.dto.response.MinutesVersionResponse;
import vn.meetmate.meeting.dto.response.MinutesVersionSummaryResponse;
import vn.meetmate.meeting.dto.response.MinutesViewResponse;
import vn.meetmate.meeting.dto.response.ProcessingStateResponse;
import vn.meetmate.meeting.service.MinutesService;

import java.util.List;
import java.util.UUID;

/**
 * Biên bản (docs/api/meeting-service-openapi.yaml, tag Minutes). Xem theo V10; sửa, mở lại, tạo lại: chủ trì.
 * Xuất file (UC-SUM-06) thuộc việc khác.
 */
@RestController
@RequestMapping("/api/v1/meetings/{meetingId}/minutes")
public class MinutesController {
    private final MinutesService minutes;

    public MinutesController(MinutesService minutes) {
        this.minutes = minutes;
    }

    /**
     * GET /api/v1/meetings/{meetingId}/minutes
     * Mục đích: Biên bản theo quyền người xem; chưa có thì minutes null kèm processing (UC-SUM-02).
     * Lỗi: 404 NOT_FOUND, 410 MINUTES_EXPIRED, 503 TEAM_SERVICE_UNAVAILABLE.
     */
    @GetMapping
    public MinutesViewResponse view(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return minutes.view(actor, meetingId);
    }

    /**
     * PUT /api/v1/meetings/{meetingId}/minutes
     * Mục đích: Chủ trì lưu phiên bản mới nguồn HOST (UC-SUM-03). Lỗi: 400 VALIDATION_ERROR, 403 FORBIDDEN,
     * 404 NOT_FOUND, 409 INVALID_STATE (biên bản không DRAFT), CONCURRENT_UPDATE (có phiên bản mới hơn).
     */
    @PutMapping
    public MinutesViewResponse save(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                    @Valid @RequestBody SaveMinutesRequest request) {
        return minutes.save(actor, meetingId, request.baseVersionNumber(), request.content());
    }

    /**
     * GET /api/v1/meetings/{meetingId}/minutes/versions
     * Mục đích: Lịch sử phiên bản, mới nhất trước (UC-SUM-02 A1). Quyền: người được mời. Lỗi: 404 NOT_FOUND.
     */
    @GetMapping("/versions")
    public List<MinutesVersionSummaryResponse> versions(@AuthenticationPrincipal Actor actor,
                                                        @PathVariable UUID meetingId) {
        return minutes.versions(actor, meetingId);
    }

    /**
     * GET /api/v1/meetings/{meetingId}/minutes/versions/{versionNumber}
     * Mục đích: Một phiên bản cụ thể (UC-SUM-02 A1). Quyền: người được mời. Lỗi: 404 NOT_FOUND.
     */
    @GetMapping("/versions/{versionNumber}")
    public MinutesVersionResponse version(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                          @PathVariable @Min(1) int versionNumber) {
        return minutes.version(actor, meetingId, versionNumber);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/minutes/publish
     * Mục đích: Phát hành phiên bản mới nhất, phát minutes.published (UC-SUM-05). Desktop tự kiểm việc SUGGESTED
     * qua task-service trước khi gọi. Lỗi: 400 MINUTES_EMPTY, 403 FORBIDDEN, 404 NOT_FOUND, 409 INVALID_STATE,
     * CONCURRENT_UPDATE (versionNumber khác phiên bản mới nhất), 410 MINUTES_EXPIRED.
     */
    @PostMapping("/publish")
    public MinutesViewResponse publish(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                       @Valid @RequestBody PublishMinutesRequest request) {
        return minutes.publish(actor, meetingId, request.versionNumber());
    }

    /**
     * POST /api/v1/meetings/{meetingId}/minutes/reopen
     * Mục đích: Mở lại biên bản PUBLISHED để sửa (UC-SUM-03 A2). Lỗi: 403 FORBIDDEN, 404 NOT_FOUND,
     * 409 INVALID_STATE.
     */
    @PostMapping("/reopen")
    public MinutesViewResponse reopen(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return minutes.reopen(actor, meetingId);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/minutes/regenerate
     * Mục đích: Tạo lại tóm tắt bằng AI, tối đa 5 lần (UC-SUM-04, V11). Lỗi: 403 FORBIDDEN, 404 NOT_FOUND,
     * 409 INVALID_STATE, REPROCESS_LIMIT_REACHED, PROCESSING_IN_PROGRESS; 410 TRANSCRIPT_EXPIRED;
     * 503 AI_SERVICE_UNAVAILABLE.
     */
    @PostMapping("/regenerate")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ProcessingStateResponse regenerate(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                              @RequestBody(required = false) RegenerateMinutesRequest request) {
        return minutes.regenerate(actor, meetingId, request != null && request.reextract());
    }
}
