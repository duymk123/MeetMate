package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.response.MeetingDetailResponse;

import java.util.UUID;

/** Vòng đời cuộc họp sau khi lên lịch: bắt đầu, tạm dừng, tiếp tục, kết thúc (UC-MEET-06, 07, 09). */
public interface MeetingLifecycleService {

    /** UC-MEET-06: chủ trì chuyển SCHEDULED sang LIVE, phát meeting.started. */
    MeetingDetailResponse start(Actor actor, UUID meetingId);

    /** UC-MEET-07: chủ trì chuyển LIVE sang PAUSED, phát meeting.paused. */
    MeetingDetailResponse pause(Actor actor, UUID meetingId);

    /** UC-MEET-07: chủ trì chuyển PAUSED sang LIVE, phát meeting.resumed. */
    MeetingDetailResponse resume(Actor actor, UUID meetingId);

    /** UC-MEET-09: chủ trì kết thúc, phát meeting.ended. Gọi lặp khi đã ENDED trả trạng thái hiện tại. */
    MeetingDetailResponse end(Actor actor, UUID meetingId);

    /** UC-MEET-09 A1: tự kết thúc cuộc họp quá V07. Trả số cuộc họp đã kết thúc. */
    int endOverdueMeetings();
}
