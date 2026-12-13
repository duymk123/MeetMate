package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;

import java.time.Instant;
import java.util.UUID;

/** Participant. sendsAudio: máy người này gửi audio theo chế độ thu âm. */
public record ParticipantResponse(UUID userId, String displayName, String avatarUrl, ParticipantRole role,
                                  ParticipantStatus status, Instant joinedAt, boolean sendsAudio) {
}
