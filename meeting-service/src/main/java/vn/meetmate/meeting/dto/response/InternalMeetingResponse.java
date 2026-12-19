package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.entity.Meeting;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * InternalMeeting (meeting-service-openapi.yaml): cuộc họp kèm giá trị đã chụp, cho ai-service và task-service.
 * participants gồm cả người REMOVED, bên gọi đọc status để lọc.
 */
public record InternalMeetingResponse(UUID meetingId, UUID teamId, String title, MeetingStatus status,
                                      CaptureMode captureMode, LlmMode llmMode, UUID hostId, String timezone,
                                      Instant startedAt, Instant endedAt, int transcriptRetentionDays,
                                      FocusPolicyResponse focusPolicy, List<AgendaItemResponse> agenda,
                                      List<ParticipantResponse> participants) {

    public static InternalMeetingResponse from(Meeting meeting) {
        return new InternalMeetingResponse(meeting.getId(), meeting.getTeamId(), meeting.getTitle(),
                meeting.getStatus(), meeting.getCaptureMode(), meeting.getLlmMode(), meeting.getHostId(),
                meeting.getTimezone(), meeting.getStartedAt(), meeting.getEndedAt(),
                meeting.getTranscriptRetentionDays(),
                new FocusPolicyResponse(meeting.isFocusEnabled(), meeting.getFocusLevel(), meeting.isCameraEnabled(),
                        List.copyOf(meeting.getFocusAppExceptions())),
                meeting.getAgenda().stream().map(a -> new AgendaItemResponse(a.getPosition(), a.getTitle())).toList(),
                meeting.getParticipants().stream()
                        .sorted(MeetingDetailResponse.INVITEE_ORDER)
                        .map(ParticipantResponse::from)
                        .toList());
    }
}
