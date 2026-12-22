package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.entity.MeetingParticipant;

import java.time.Instant;
import java.util.UUID;

/**
 * Participant. sendsAudio: máy người này được gửi audio theo chế độ thu âm. micOn, cameraOn: mic, camera của MeetMate
 * đang bật, luôn false khi không JOINED. joinedAt là lần vào phòng gần nhất.
 */
public record ParticipantResponse(UUID userId, String displayName, String avatarUrl, ParticipantRole role,
                                  ParticipantStatus status, Instant joinedAt, boolean sendsAudio, boolean micOn,
                                  boolean cameraOn) {

    public static ParticipantResponse from(MeetingParticipant participant) {
        boolean joined = participant.getStatus() == ParticipantStatus.JOINED;
        return new ParticipantResponse(participant.getUserId(), participant.getDisplayName(), null,
                participant.getRole(), participant.getStatus(), participant.getLastJoinedAt(),
                participant.isSendsAudio(), joined && participant.isMicOn(), joined && participant.isCameraOn());
    }
}
