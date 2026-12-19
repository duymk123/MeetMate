package vn.meetmate.meeting.repository;

import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.MinutesStatus;
import vn.meetmate.meeting.common.ProcessingStatus;

import java.time.Instant;
import java.util.UUID;

/**
 * Một dòng danh sách cuộc họp, đọc bằng một câu SQL từ meetings, meeting_participants, meeting_consents, minutes.
 *
 * @param invited       người gọi có trong meeting_participants và chưa REMOVED
 * @param consented     người gọi đã đồng ý terms_version hiện tại
 * @param minutesStatus null khi cuộc họp chưa có biên bản
 */
public record MeetingSummaryRow(UUID meetingId, UUID teamId, String teamName, String title, MeetingStatus status,
                                CaptureMode captureMode, Instant scheduledStartAt, Instant startedAt, Instant endedAt,
                                String timezone, UUID hostId, String hostName, boolean invited, boolean consented,
                                ProcessingStatus processingStatus, MinutesStatus minutesStatus) {
}
