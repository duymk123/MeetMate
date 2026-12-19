package vn.meetmate.focus.controller;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.Page;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.focus.common.Actor;
import vn.meetmate.focus.dto.response.MyFocusMeeting;
import vn.meetmate.focus.dto.response.ParticipantFocusDetail;
import vn.meetmate.focus.service.MyFocusService;

import java.util.UUID;

/** Dữ liệu giám sát của người đang đăng nhập, userId lấy từ JWT (UC-FOCUS-06, SCR-17 và SCR-11). */
@RestController
@RequestMapping("/api/v1/focus/me/meetings")
public class MyFocusController {
    private final MyFocusService service;

    public MyFocusController(MyFocusService service) {
        this.service = service;
    }

    /**
     * GET /api/v1/focus/me/meetings?page=&size=
     * Mục đích: Các cuộc họp tôi từng được giám sát còn dữ liệu, mới nhất trước. size từ 1 đến 100, mặc định 20.
     * Lỗi: 400 VALIDATION_ERROR.
     */
    @GetMapping
    public Page<MyFocusMeeting> meetings(@AuthenticationPrincipal Actor actor,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return service.meetings(actor, page, size);
    }

    /**
     * GET /api/v1/focus/me/meetings/{meetingId}
     * Mục đích: Báo cáo và cảnh báo của tôi trong một cuộc họp. Trong lúc họp thì report là null.
     * Lỗi: 404 NOT_FOUND khi tôi không có phiên giám sát; 410 FOCUS_REPORT_EXPIRED khi dữ liệu đã bị xóa.
     */
    @GetMapping("/{meetingId}")
    public ParticipantFocusDetail detail(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return service.detail(actor, meetingId);
    }
}
