package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.CreateMeetingRequest;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;

public interface MeetingService {

    /** created false khi gửi lặp cùng Idempotency-Key và trả lại cuộc họp đã tạo. */
    record CreateResult(MeetingDetailResponse meeting, boolean created) {
    }

    /** UC-MEET-01: lên lịch hoặc họp ngay; người gọi là chủ trì. */
    CreateResult create(Actor actor, CreateMeetingRequest request, String idempotencyKey);
}
