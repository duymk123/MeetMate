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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.DisputeWarningRequest;
import vn.meetmate.focus.dto.request.EndWarningRequest;
import vn.meetmate.focus.dto.request.RaiseWarningRequest;
import vn.meetmate.focus.dto.request.ResolveDisputeRequest;
import vn.meetmate.focus.dto.response.WarningResponse;
import vn.meetmate.focus.service.FocusWarningService;
import vn.meetmate.focus.service.WarningDisputeService;

import java.util.UUID;

/**
 * Gửi, kết thúc, xác nhận, giải trình, xử lý một cảnh báo (tag Warnings và Disputes của
 * docs/api/focus-service-openapi.yaml). Cảnh báo đã bị xóa theo BR-FOCUS-05 trả 404 NOT_FOUND như ID không tồn tại.
 */
@RestController
@RequestMapping("/api/v1/focus")
public class FocusWarningController {
    private final FocusWarningService warnings;
    private final WarningDisputeService disputes;

    public FocusWarningController(FocusWarningService warnings, WarningDisputeService disputes) {
        this.warnings = warnings;
        this.disputes = disputes;
    }

    /**
     * POST /api/v1/focus/sessions/{sessionId}/warnings
     * Mục đích: Desktop gửi cảnh báo khi tín hiệu vượt ngưỡng (UC-FOCUS-04). 201 khi tạo mới, 200 khi gửi lặp cùng
     * clientEventId. Nhận cảnh báo gửi muộn tới 5 phút sau khi cuộc họp kết thúc.
     * Quyền: chủ phiên, người khác nhận 404.
     * Lỗi: 400 VALIDATION_ERROR, SIGNAL_NOT_ENABLED; 404 NOT_FOUND (gồm phiên đã đóng); 409 INVALID_STATE khi
     * startedAt ngoài khoảng LIVE.
     */
    @PostMapping("/sessions/{sessionId}/warnings")
    public ResponseEntity<WarningResponse> raise(@AuthenticationPrincipal Actor actor, @PathVariable UUID sessionId,
                                                 @Valid @RequestBody RaiseWarningRequest request) {
        FocusWarningService.Raised raised = warnings.raise(actor, sessionId, request);
        return ResponseEntity.status(raised.created() ? HttpStatus.CREATED : HttpStatus.OK).body(raised.warning());
    }

    /**
     * PATCH /api/v1/focus/warnings/{warningId}
     * Mục đích: Báo tín hiệu đã hết (UC-FOCUS-04 A1).
     * Quyền: chủ cảnh báo, người khác nhận 404.
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 409 INVALID_STATE khi đã có endedAt khác.
     */
    @PatchMapping("/warnings/{warningId}")
    public WarningResponse end(@AuthenticationPrincipal Actor actor, @PathVariable UUID warningId,
                               @Valid @RequestBody EndWarningRequest request) {
        return warnings.end(actor, warningId, request.endedAt());
    }

    /**
     * POST /api/v1/focus/warnings/{warningId}/acknowledge
     * Mục đích: Người bị cảnh báo xác nhận (UC-FOCUS-06 A1).
     * Quyền: chủ cảnh báo, người khác nhận 404.
     * Lỗi: 404 NOT_FOUND; 409 INVALID_STATE khi cảnh báo không còn RAISED.
     */
    @PostMapping("/warnings/{warningId}/acknowledge")
    public WarningResponse acknowledge(@AuthenticationPrincipal Actor actor, @PathVariable UUID warningId) {
        return disputes.acknowledge(actor, warningId);
    }

    /**
     * POST /api/v1/focus/warnings/{warningId}/disputes
     * Mục đích: Giải trình một cảnh báo, mỗi cảnh báo một lần (UC-FOCUS-07).
     * Quyền: chủ cảnh báo, người khác nhận 404.
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 409 DISPUTE_ALREADY_EXISTS, DISPUTE_WINDOW_CLOSED, INVALID_STATE
     * (chưa có báo cáo).
     */
    @PostMapping("/warnings/{warningId}/disputes")
    @ResponseStatus(HttpStatus.CREATED)
    public WarningResponse dispute(@AuthenticationPrincipal Actor actor, @PathVariable UUID warningId,
                                   @Valid @RequestBody DisputeWarningRequest request) {
        return disputes.dispute(actor, warningId, request);
    }

    /**
     * POST /api/v1/focus/warnings/{warningId}/dispute-resolution
     * Mục đích: Chủ trì giữ (UPHOLD) hoặc bỏ (DISMISS) cảnh báo đã giải trình (UC-FOCUS-08).
     * Quyền: chủ trì. Người từng được giám sát trong cuộc họp nhận 403, người ngoài nhận 404.
     * Lỗi: 400 VALIDATION_ERROR; 403 FORBIDDEN; 404 NOT_FOUND; 409 INVALID_STATE, DISPUTE_REVIEW_CLOSED.
     */
    @PostMapping("/warnings/{warningId}/dispute-resolution")
    public WarningResponse resolve(@AuthenticationPrincipal Actor actor, @PathVariable UUID warningId,
                                   @Valid @RequestBody ResolveDisputeRequest request) {
        return disputes.resolve(actor, warningId, request);
    }
}
