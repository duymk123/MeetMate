package vn.meetmate.meeting.service;

import org.springframework.data.domain.Page;
import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.CreateMeetingRequest;
import vn.meetmate.meeting.dto.request.MeetingListRequest;
import vn.meetmate.meeting.dto.request.UpdateMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;
import vn.meetmate.meeting.dto.response.MeetingSummaryResponse;

import java.util.UUID;

public interface MeetingService {

    /** created false khi gửi lặp cùng Idempotency-Key và trả lại cuộc họp đã tạo. */
    record CreateResult(MeetingDetailResponse meeting, boolean created) {
    }

    /** UC-MEET-01: lên lịch hoặc họp ngay; người gọi là chủ trì. */
    CreateResult create(Actor actor, CreateMeetingRequest request, String idempotencyKey);

    /** UC-MEET-02: chủ trì sửa cuộc họp SCHEDULED, kiểm version (khóa lạc quan). */
    MeetingDetailResponse update(Actor actor, UUID meetingId, UpdateMeetingRequest request);

    /** UC-MEET-02 A1: chủ trì hủy cuộc họp SCHEDULED. */
    MeetingDetailResponse cancel(Actor actor, UUID meetingId, String reason);

    /** UC-MEET-03: cuộc họp người gọi được mời trên mọi nhóm (teamId null) hoặc một nhóm, trừ REMOVED. */
    Page<MeetingSummaryResponse> listMine(Actor actor, UUID teamId, MeetingListRequest request);

    /**
     * UC-MEET-03: cuộc họp của một nhóm. Người gọi phải là thành viên (hỏi team-service). Thêm cuộc họp ENDED có
     * biên bản đã phát hành mà người gọi không được mời (MINUTES_ONLY, V10).
     */
    Page<MeetingSummaryResponse> listTeam(Actor actor, UUID teamId, MeetingListRequest request);

    /** UC-MEET-03: chi tiết cho người được mời chưa REMOVED; người khác nhận NOT_FOUND. */
    MeetingDetailResponse get(Actor actor, UUID meetingId);
}
