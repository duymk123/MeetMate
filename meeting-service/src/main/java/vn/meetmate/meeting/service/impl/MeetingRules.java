package vn.meetmate.meeting.service.impl;

import vn.meetmate.meeting.common.Actor;
import vn.meetmate.meeting.common.ErrorCode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;
import vn.meetmate.meeting.exception.BusinessException;

import java.util.List;
import java.util.Map;

/** Kiểm quyền và trạng thái dùng chung cho các service của cuộc họp. */
final class MeetingRules {

    private MeetingRules() {
    }

    /** Người được mời trừ REMOVED. */
    static List<MeetingParticipant> activeParticipants(Meeting meeting) {
        return meeting.getParticipants().stream().filter(p -> p.getStatus() != ParticipantStatus.REMOVED).toList();
    }

    /** UC-MEET-03, UC-MEET-05 E2: người không được mời hoặc đã REMOVED nhận 404 như cuộc họp không tồn tại. */
    static MeetingParticipant requireInvited(Meeting meeting, Actor actor) {
        return activeParticipants(meeting).stream()
                .filter(p -> p.getUserId().equals(actor.userId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "Meeting not found"));
    }

    /** Người không được mời (hoặc đã REMOVED) nhận 404; người được mời khác nhận 403. */
    static MeetingParticipant requireHost(Meeting meeting, Actor actor) {
        MeetingParticipant participant = requireInvited(meeting, actor);
        if (participant.getRole() != ParticipantRole.HOST) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "Only the host can change this meeting");
        }
        return participant;
    }

    /** Cuộc họp đã ENDED hoặc CANCELLED. */
    static boolean isFinished(Meeting meeting) {
        return meeting.getStatus() == MeetingStatus.ENDED || meeting.getStatus() == MeetingStatus.CANCELLED;
    }

    static BusinessException invalidState(MeetingStatus current) {
        return new BusinessException(ErrorCode.INVALID_STATE, "Meeting is " + current,
                Map.of("currentStatus", current.name()));
    }
}
