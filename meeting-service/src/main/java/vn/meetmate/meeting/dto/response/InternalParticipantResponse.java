package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;

import java.util.UUID;

/**
 * InternalParticipant (meeting-service-openapi.yaml): quyền của một người trong cuộc họp, để kiểm luồng audio, mở
 * phiên giám sát, quyền SUBSCRIBE topic, quyền xem phiên âm. consentValid: đã đồng ý termsVersion hiện tại.
 * displayName: tên đã chụp trong cuộc họp, focus-service lưu vào phiên giám sát để hiện trong báo cáo.
 */
public record InternalParticipantResponse(UUID meetingId, UUID teamId, UUID userId, String displayName,
                                          ParticipantRole role, ParticipantStatus status, MeetingStatus meetingStatus,
                                          boolean consentValid, boolean sendsAudio) {
}
