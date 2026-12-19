package vn.meetmate.focus.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.AtTimeRequest;
import vn.meetmate.focus.dto.request.OpenSessionRequest;
import vn.meetmate.focus.dto.request.UpdateSessionRequest;
import vn.meetmate.focus.dto.response.FocusSessionBundle;
import vn.meetmate.focus.dto.response.FocusSessionResponse;
import vn.meetmate.focus.service.FocusSessionService;

import java.util.UUID;

/**
 * Phiên giám sát của người gọi (tag Sessions của docs/api/focus-service-openapi.yaml, UC-FOCUS-02). Phiên của người
 * khác trả 404 NOT_FOUND như ID không tồn tại.
 */
@RestController
@RequestMapping("/api/v1/focus/sessions")
public class FocusSessionController {
    private final FocusSessionService service;

    public FocusSessionController(FocusSessionService service) {
        this.service = service;
    }

    /**
     * POST /api/v1/focus/sessions
     * Mục đích: Mở phiên giám sát, trả chính sách đã khóa để focus engine chạy. 201 khi tạo phiên mới, 200 khi phiên
     * đang mở hoặc mở lại phiên cũ sau khi vào lại phòng.
     * Quyền: người tham gia JOINED, đã đồng ý điều khoản, cuộc họp LIVE có bật giám sát.
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 409 INVALID_STATE, CONSENT_REQUIRED, FOCUS_NOT_ENABLED;
     * 503 MEETING_SERVICE_UNAVAILABLE.
     */
    @PostMapping
    public ResponseEntity<FocusSessionBundle> open(@AuthenticationPrincipal Actor actor,
                                                   @Valid @RequestBody OpenSessionRequest request) {
        FocusSessionService.Opened opened = service.open(actor, request);
        return ResponseEntity.status(opened.created() ? HttpStatus.CREATED : HttpStatus.OK).body(opened.bundle());
    }

    /**
     * PATCH /api/v1/focus/sessions/{sessionId}
     * Mục đích: Báo tín hiệu không đo được trên máy, ví dụ mất quyền camera (UC-FOCUS-02 E1, E2).
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND.
     */
    @PatchMapping("/{sessionId}")
    public FocusSessionResponse update(@AuthenticationPrincipal Actor actor, @PathVariable UUID sessionId,
                                       @Valid @RequestBody UpdateSessionRequest request) {
        return service.updateSignals(actor, sessionId, request.unavailableSignals());
    }

    /**
     * POST /api/v1/focus/sessions/{sessionId}/pause
     * Mục đích: Người tham gia tự tạm dừng giám sát (UC-FOCUS-02 A1).
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 409 INVALID_STATE khi phiên không ACTIVE.
     */
    @PostMapping("/{sessionId}/pause")
    public FocusSessionResponse pause(@AuthenticationPrincipal Actor actor, @PathVariable UUID sessionId,
                                      @Valid @RequestBody AtTimeRequest request) {
        return service.pause(actor, sessionId, request.at());
    }

    /**
     * POST /api/v1/focus/sessions/{sessionId}/resume
     * Mục đích: Tiếp tục giám sát sau khi tự tạm dừng.
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 409 INVALID_STATE khi phiên không SELF_PAUSED.
     */
    @PostMapping("/{sessionId}/resume")
    public FocusSessionResponse resume(@AuthenticationPrincipal Actor actor, @PathVariable UUID sessionId,
                                       @Valid @RequestBody AtTimeRequest request) {
        return service.resume(actor, sessionId, request.at());
    }

    /**
     * POST /api/v1/focus/sessions/{sessionId}/close
     * Mục đích: Đóng phiên và cảnh báo còn mở khi rời phòng (UC-FOCUS-02 A3). Đóng lặp trả 200.
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND.
     */
    @PostMapping("/{sessionId}/close")
    public FocusSessionResponse close(@AuthenticationPrincipal Actor actor, @PathVariable UUID sessionId,
                                      @Valid @RequestBody AtTimeRequest request) {
        return service.close(actor, sessionId, request.at());
    }
}
