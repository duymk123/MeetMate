package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.CallMode;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.EndReason;
import vn.meetmate.meeting.common.LlmMode;
import vn.meetmate.meeting.common.MeetingAccess;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ParticipantRole;
import vn.meetmate.meeting.common.ParticipantStatus;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.MeetingParticipant;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * MeetingDetail (MeetingSummary cộng phần chi tiết) nhìn từ người gọi: myRole, myStatus, consentRequired theo
 * người gọi. Người gọi phải có trong meeting_participants; service kiểm trước khi map.
 */
public record MeetingDetailResponse(
        UUID meetingId,
        UUID teamId,
        String teamName,
        String title,
        MeetingStatus status,
        CaptureMode captureMode,
        Instant scheduledStartAt,
        Instant startedAt,
        Instant endedAt,
        String timezone,
        PersonRef host,
        MeetingAccess access,
        boolean consentRequired,
        ProcessingStatus processingStatus,
        MinutesStatus minutesStatus,
        String description,
        int expectedDurationMinutes,
        List<AgendaItemResponse> agenda,
        CallMode callMode,
        String externalMeetingUrl,
        int termsVersion,
        LlmMode llmMode,
        int transcriptRetentionDays,
        Integer minutesRetentionDays,
        FocusPolicyResponse focusPolicy,
        Instant opensAt,
        Instant autoEndAt,
        List<PauseIntervalResponse> pauses,
        EndReason endReason,
        ParticipantRole myRole,
        ParticipantStatus myStatus,
        List<ParticipantResponse> invitees,
        long version) {

    /** V06: chủ trì bắt đầu được từ 30 phút trước giờ hẹn. */
    public static final Duration OPENS_BEFORE_START = Duration.ofMinutes(30);

    /** Chủ trì trước, rồi theo tên hiển thị. */
    public static final Comparator<MeetingParticipant> INVITEE_ORDER = Comparator
            .comparing((MeetingParticipant p) -> p.getRole() != ParticipantRole.HOST)
            .thenComparing(MeetingParticipant::getDisplayName, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(MeetingParticipant::getUserId);

    /** Cuộc họp chưa có biên bản (SCHEDULED, vừa tạo, vừa sửa, vừa hủy). */
    public static MeetingDetailResponse from(Meeting meeting, MeetingParticipant viewer, boolean consentRequired) {
        return from(meeting, viewer, consentRequired, null);
    }

    /**
     * @param meeting         đã nạp agenda và participants
     * @param viewer          participant của người gọi
     * @param consentRequired người gọi chưa đồng ý termsVersion hiện tại
     * @param minutesStatus   minutes.status, null khi chưa có biên bản
     */
    public static MeetingDetailResponse from(Meeting meeting, MeetingParticipant viewer, boolean consentRequired,
                                             MinutesStatus minutesStatus) {
        MeetingParticipant host = meeting.getParticipants().stream()
                .filter(p -> p.getRole() == ParticipantRole.HOST)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("Meeting " + meeting.getId() + " has no host"));
        Instant opensAt = meeting.getScheduledStartAt() == null ? null
                : meeting.getScheduledStartAt().minus(OPENS_BEFORE_START);
        return new MeetingDetailResponse(
                meeting.getId(),
                meeting.getTeamId(),
                meeting.getTeamName(),
                meeting.getTitle(),
                meeting.getStatus(),
                meeting.getCaptureMode(),
                meeting.getScheduledStartAt(),
                meeting.getStartedAt(),
                meeting.getEndedAt(),
                meeting.getTimezone(),
                new PersonRef(host.getUserId(), host.getDisplayName(), null),
                MeetingAccess.INVITED,
                consentRequired,
                meeting.getProcessingStatus(),
                minutesStatus,
                meeting.getDescription(),
                meeting.getExpectedDurationMinutes(),
                meeting.getAgenda().stream().map(a -> new AgendaItemResponse(a.getPosition(), a.getTitle())).toList(),
                meeting.getCallMode(),
                meeting.getExternalMeetingUrl(),
                meeting.getTermsVersion(),
                meeting.getLlmMode(),
                meeting.getTranscriptRetentionDays(),
                meeting.getMinutesRetentionDays(),
                new FocusPolicyResponse(meeting.isFocusEnabled(), meeting.getFocusLevel(), meeting.isCameraEnabled(),
                        List.copyOf(meeting.getFocusAppExceptions())),
                opensAt,
                meeting.getAutoEndAt(),
                meeting.getPauses().stream()
                        .map(p -> new PauseIntervalResponse(p.getPausedAtMs(), p.getResumedAtMs()))
                        .toList(),
                meeting.getEndReason(),
                viewer.getRole(),
                viewer.getStatus(),
                meeting.getParticipants().stream()
                        .filter(p -> p.getStatus() != ParticipantStatus.REMOVED)
                        .sorted(INVITEE_ORDER)
                        .map(ParticipantResponse::from)
                        .toList(),
                meeting.getVersion());
    }
}
