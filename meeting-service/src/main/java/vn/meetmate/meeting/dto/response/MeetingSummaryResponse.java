package vn.meetmate.meeting.dto.response;

import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.MeetingAccess;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.repository.MeetingSummaryRow;

import java.time.Instant;
import java.util.UUID;

/** MeetingSummary: một dòng của SCR-08, SCR-06 (UC-MEET-03), nhìn từ người gọi. */
public record MeetingSummaryResponse(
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
        MinutesStatus minutesStatus) {

    /** Người không được mời (MINUTES_ONLY) không tham gia nên không cần đồng ý điều khoản. */
    public static MeetingSummaryResponse from(MeetingSummaryRow row) {
        return new MeetingSummaryResponse(
                row.meetingId(),
                row.teamId(),
                row.teamName(),
                row.title(),
                row.status(),
                row.captureMode(),
                row.scheduledStartAt(),
                row.startedAt(),
                row.endedAt(),
                row.timezone(),
                new PersonRef(row.hostId(), row.hostName(), null),
                row.invited() ? MeetingAccess.INVITED : MeetingAccess.MINUTES_ONLY,
                row.invited() && !row.consented(),
                row.processingStatus(),
                row.minutesStatus());
    }
}
