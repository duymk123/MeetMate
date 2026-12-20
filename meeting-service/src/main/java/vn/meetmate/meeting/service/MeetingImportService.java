package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.request.ImportMeetingRequest;
import vn.meetmate.meeting.service.MeetingService.CreateResult;

/** UC-MEET-10: tạo cuộc họp IMPORT từ file ghi âm đã tải lên ai-service. */
public interface MeetingImportService {

    /** Người gọi là chủ trì. created false khi gửi lặp cùng Idempotency-Key. */
    CreateResult importMeeting(Actor actor, ImportMeetingRequest request, String idempotencyKey);
}
