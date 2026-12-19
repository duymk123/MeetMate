package vn.meetmate.meeting.service;

import vn.meetmate.meeting.dto.response.InternalMeetingResponse;
import vn.meetmate.meeting.dto.response.InternalParticipantResponse;
import vn.meetmate.meeting.dto.response.ViewableMeetingsResponse;

import java.util.UUID;

/** API nội bộ cho ai-service, task-service, focus-service, notification-service (NEN-MEET-02). Chỉ đọc. */
public interface InternalMeetingService {

    /** 404 NOT_FOUND khi không có cuộc họp. */
    InternalMeetingResponse getMeeting(UUID meetingId);

    /** 404 NOT_FOUND khi không có cuộc họp, NOT_A_PARTICIPANT khi người này không được mời. Gồm cả REMOVED. */
    InternalParticipantResponse getParticipant(UUID meetingId, UUID userId);

    /** Cuộc họp ENDED của nhóm mà người này được mời và chưa REMOVED (BR-TRANS-03). */
    ViewableMeetingsResponse viewableMeetings(UUID teamId, UUID userId);
}
