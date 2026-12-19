package vn.meetmate.meeting.controller;

import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.dto.request.CancelMeetingRequest;
import vn.meetmate.meeting.dto.request.CreateMeetingRequest;
import vn.meetmate.meeting.dto.request.MeetingListRequest;
import vn.meetmate.meeting.dto.request.UpdateMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.MeetingSummaryResponse;
import vn.meetmate.meeting.service.MeetingService;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Cuộc họp của người dùng đang đăng nhập (docs/api/meeting-service-openapi.yaml, tag Meetings). */
@RestController
@RequestMapping("/api/v1/meetings")
public class MeetingController {
    private final MeetingService meetingService;

    public MeetingController(MeetingService meetingService) {
        this.meetingService = meetingService;
    }

    /**
     * POST /api/v1/meetings
     * Mục đích: Lên lịch cuộc họp, hoặc họp ngay khi bỏ trống scheduledStartAt (UC-MEET-01).
     * Quyền: thành viên nhóm; người gọi là chủ trì (BR-MEET-01). Không là thành viên thì 404.
     * Header Idempotency-Key (UUID) tùy chọn: gửi lại cùng key cùng nội dung trả 200 với cuộc họp cũ; khác nội
     * dung trả 409 IDEMPOTENCY_KEY_REUSED. Tạo mới trả 201.
     * Lỗi: 400 VALIDATION_ERROR, INVITEE_NOT_TEAM_MEMBER (kèm userIds), CAMERA_NOT_ALLOWED_BY_TEAM;
     * 503 TEAM_SERVICE_UNAVAILABLE.
     */
    @PostMapping
    public ResponseEntity<MeetingDetailResponse> create(@AuthenticationPrincipal Actor actor,
                                                        @RequestHeader(value = "Idempotency-Key", required = false)
                                                        String idempotencyKey,
                                                        @Valid @RequestBody CreateMeetingRequest request) {
        var result = meetingService.create(actor, request, idempotencyKey);
        return ResponseEntity.status(result.created() ? HttpStatus.CREATED : HttpStatus.OK).body(result.meeting());
    }

    /**
     * GET /api/v1/meetings?teamId=&status=&from=&to=&q=&page=&size=&sort=
     * Mục đích: Cuộc họp của một nhóm (UC-MEET-03, SCR-06): cuộc họp người gọi được mời (access INVITED), cộng cuộc
     * họp ENDED có biên bản đã phát hành mà người gọi không được mời (MINUTES_ONLY, V10) khi status để trống hoặc
     * có ENDED.
     * Quyền: thành viên nhóm (hỏi team-service); không là thành viên thì 404.
     * Tham số: status lặp được (status=LIVE&status=PAUSED); from (gồm mốc), to (không gồm mốc) lọc theo
     * scheduledStartAt; q tìm theo tiêu đề, tối đa 100 ký tự; size 1 đến 50, mặc định 20; sort scheduledStartAt hoặc
     * createdAt, mặc định scheduledStartAt,asc.
     * Lỗi: 400 VALIDATION_ERROR; 404 NOT_FOUND; 503 TEAM_SERVICE_UNAVAILABLE.
     */
    @GetMapping
    public Page<MeetingSummaryResponse> listTeam(@AuthenticationPrincipal Actor actor,
                                                 @RequestParam UUID teamId,
                                                 @RequestParam(name = "status", required = false)
                                                 List<MeetingStatus> statuses,
                                                 @RequestParam(required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                 @RequestParam(required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 Sort sort) {
        return meetingService.listTeam(actor, teamId,
                new MeetingListRequest(statuses, from, to, q, page, size, sort));
    }

    /**
     * GET /api/v1/meetings/me?teamId=&status=&from=&to=&q=&page=&size=&sort=
     * Mục đích: Cuộc họp người gọi được mời trên mọi nhóm, hoặc một nhóm khi có teamId (UC-MEET-03, SCR-08). Không
     * gồm cuộc họp người gọi bị REMOVED. Tab "Sắp tới" gửi status=SCHEDULED.
     * Quyền: người dùng đã đăng nhập. Tham số và lỗi 400 như GET /api/v1/meetings.
     */
    @GetMapping("/me")
    public Page<MeetingSummaryResponse> listMine(@AuthenticationPrincipal Actor actor,
                                                 @RequestParam(required = false) UUID teamId,
                                                 @RequestParam(name = "status", required = false)
                                                 List<MeetingStatus> statuses,
                                                 @RequestParam(required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
                                                 @RequestParam(required = false)
                                                 @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
                                                 @RequestParam(required = false) String q,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "20") int size,
                                                 Sort sort) {
        return meetingService.listMine(actor, teamId,
                new MeetingListRequest(statuses, from, to, q, page, size, sort));
    }

    /**
     * GET /api/v1/meetings/{meetingId}
     * Mục đích: Chi tiết cuộc họp kèm myRole, myStatus, consentRequired của người gọi (UC-MEET-03 bước 3).
     * Quyền: người được mời chưa REMOVED. Người khác, kể cả thành viên nhóm, nhận 404; họ mở biên bản đã phát hành
     * qua /minutes.
     */
    @GetMapping("/{meetingId}")
    public MeetingDetailResponse get(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId) {
        return meetingService.get(actor, meetingId);
    }

    /**
     * PATCH /api/v1/meetings/{meetingId}
     * Mục đích: Sửa cuộc họp còn SCHEDULED (UC-MEET-02). Trường bỏ trống giữ nguyên; đổi captureMode hoặc
     * focusPolicy thì termsVersion tăng và đồng ý cũ mất hiệu lực (BR-MEET-05).
     * Quyền: chủ trì. Người không được mời nhận 404, người được mời khác nhận 403.
     * Lỗi: 400 VALIDATION_ERROR, INVITEE_NOT_TEAM_MEMBER, CAMERA_NOT_ALLOWED_BY_TEAM; 409 INVALID_STATE,
     * CONCURRENT_UPDATE (version cũ); 503 TEAM_SERVICE_UNAVAILABLE.
     */
    @PatchMapping("/{meetingId}")
    public MeetingDetailResponse update(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                        @Valid @RequestBody UpdateMeetingRequest request) {
        return meetingService.update(actor, meetingId, request);
    }

    /**
     * POST /api/v1/meetings/{meetingId}/cancel
     * Mục đích: Hủy cuộc họp còn SCHEDULED, lý do tùy chọn tối đa 500 ký tự (UC-MEET-02 A1).
     * Quyền: chủ trì. Lỗi: 403, 404 như khi sửa; 409 INVALID_STATE kèm currentStatus.
     */
    @PostMapping("/{meetingId}/cancel")
    public MeetingDetailResponse cancel(@AuthenticationPrincipal Actor actor, @PathVariable UUID meetingId,
                                        @Valid @RequestBody(required = false) CancelMeetingRequest request) {
        return meetingService.cancel(actor, meetingId, request == null ? null : request.reason());
    }
}
