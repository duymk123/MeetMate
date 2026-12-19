package vn.meetmate.focus.controller;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.request.DisputeWarningRequest;
import vn.meetmate.focus.dto.request.ResolveDisputeRequest;
import vn.meetmate.focus.dto.response.WarningResponse;
import vn.meetmate.focus.service.WarningDisputeService;

import java.util.UUID;

/**
 * Xác nhận, giải trình, xử lý một cảnh báo (tag Disputes của docs/api/focus-service-openapi.yaml). Cảnh báo đã bị
 * xóa theo BR-FOCUS-05 trả 404 NOT_FOUND như ID không tồn tại.
 */
@RestController
@RequestMapping("/api/v1/focus/warnings/{warningId}")
public class FocusWarningController {
    private final WarningDisputeService service;

    public FocusWarningController(WarningDisputeService service) {
        this.service = service;
    }

    /**
     * POST /api/v1/focus/warnings/{warningId}/acknowledge
     * Mục đích: Người bị cảnh báo xác nhận (UC-FOCUS-06 A1).
     * Quyền: chủ cảnh báo, người khác nhận 404.
     * Lỗi: 404 NOT_FOUND; 409 INVALID_STATE khi cảnh báo không còn RAISED.
     */
    @PostMapping("/acknowledge")
    public WarningResponse acknowledge(@AuthenticationPrincipal Actor actor, @PathVariable UUID warningId) {
        return service.acknowledge(actor, warningId);
    }

    /**
     * POST /api/v1/focus/warnings/{warningId}/disputes
     * Mục đích: Giải trình một cảnh báo, mỗi cảnh báo một lần (UC-FOCUS-07).
     * Quyền: chủ cảnh báo, người khác nhận 404.
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 409 DISPUTE_ALREADY_EXISTS, DISPUTE_WINDOW_CLOSED, INVALID_STATE
     * (chưa có báo cáo).
     */
    @PostMapping("/disputes")
    @ResponseStatus(HttpStatus.CREATED)
    public WarningResponse dispute(@AuthenticationPrincipal Actor actor, @PathVariable UUID warningId,
                                   @Valid @RequestBody DisputeWarningRequest request) {
        return service.dispute(actor, warningId, request);
    }

    /**
     * POST /api/v1/focus/warnings/{warningId}/dispute-resolution
     * Mục đích: Chủ trì giữ (UPHOLD) hoặc bỏ (DISMISS) cảnh báo đã giải trình (UC-FOCUS-08).
     * Quyền: chủ trì. Người từng được giám sát trong cuộc họp nhận 403, người ngoài nhận 404.
     * Lỗi: 400 VALIDATION_ERROR; 403 FORBIDDEN; 404 NOT_FOUND; 409 INVALID_STATE, DISPUTE_REVIEW_CLOSED.
     */
    @PostMapping("/dispute-resolution")
    public WarningResponse resolve(@AuthenticationPrincipal Actor actor, @PathVariable UUID warningId,
                                   @Valid @RequestBody ResolveDisputeRequest request) {
        return service.resolve(actor, warningId, request);
    }
}
