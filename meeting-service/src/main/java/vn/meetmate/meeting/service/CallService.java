package vn.meetmate.meeting.service;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.dto.response.CallTokenResponse;

import java.util.UUID;

/** Cuộc gọi video trong MeetMate (C18, UC-MEET-05 A7). */
public interface CallService {

    /** Cấp vé vào phòng gọi cho người đang trong phòng họp. */
    CallTokenResponse issueToken(Actor actor, UUID meetingId);
}
