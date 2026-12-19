package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;

import java.util.UUID;

/**
 * InternalParticipant (meeting-service-openapi.yaml): quyền của một người trong cuộc họp, để kiểm luồng audio, mở
 * phiên giám sát, quyền SUBSCRIBE topic, quyền xem phiên âm. consentValid: đã đồng ý termsVersion hiện tại.
 */
public record InternalParticipantResponse(UUID meetingId, UUID teamId, UUID userId, ParticipantRole role,
                                          ParticipantStatus status, MeetingStatus meetingStatus,
                                          boolean consentValid, boolean sendsAudio) {
}
