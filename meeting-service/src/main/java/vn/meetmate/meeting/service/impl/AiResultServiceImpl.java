package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.ProcessingFailureReason;
import vn.meetmate.meeting.common.ProcessingStatus;
import vn.meetmate.meeting.entity.Meeting;
import vn.meetmate.meeting.entity.Minutes;
import vn.meetmate.meeting.entity.MinutesVersion;
import vn.meetmate.meeting.messaging.InvalidEventException;
import vn.meetmate.meeting.messaging.ProcessedEventClaimer;
import vn.meetmate.meeting.messaging.event.ProcessingFailed;
import vn.meetmate.meeting.messaging.event.ProcessingProgressed;
import vn.meetmate.meeting.messaging.event.SummaryGenerated;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;
import vn.meetmate.meeting.repository.MinutesVersionRepository;
import vn.meetmate.meeting.service.AiResultService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/**
 * Bản sao trạng thái job AI trong meetings (processing_*) và biên bản do AI tạo (DUY-14). Thứ tự giữa các topic có
 * thể đảo: trạng thái chỉ ghi khi sequence lớn hơn bản đã lưu; summary.generated không mang sequence nên không đổi
 * trạng thái job. Biên bản AI luôn bắt đầu ở DRAFT (BR-SUM-02); tạo lại không đổi PUBLISHED (mục 9.3 SYSTEM-OVERVIEW).
 */
@Service
public class AiResultServiceImpl implements AiResultService {
    private final ProcessedEventClaimer claimer;
    private final MeetingRepository meetings;
    private final MinutesRepository minutes;
    private final MinutesVersionRepository versions;
    private final Clock clock;

    public AiResultServiceImpl(ProcessedEventClaimer claimer, MeetingRepository meetings, MinutesRepository minutes,
                               MinutesVersionRepository versions, Clock clock) {
        this.claimer = claimer;
        this.meetings = meetings;
        this.minutes = minutes;
        this.versions = versions;
        this.clock = clock;
    }

    @Override
    @Transactional
    public boolean progressed(ProcessingProgressed event) {
        if (event.status() == ProcessingStatus.NOT_STARTED || event.status() == ProcessingStatus.FAILED) {
            throw new InvalidEventException("Unexpected processing status");
        }
        if (!claimer.claim(event)) return false;
        endedMeeting(event.meetingId());
        return meetings.updateProcessing(event.meetingId(), event.status(), null, event.sequence(),
                event.occurredAt(), now()) == 1;
    }

    @Override
    @Transactional
    public boolean failed(ProcessingFailed event) {
        if (!claimer.claim(event)) return false;
        Meeting meeting = endedMeeting(event.meetingId());
        boolean changed = meetings.updateProcessing(event.meetingId(), ProcessingStatus.FAILED, event.reason(),
                event.sequence(), event.occurredAt(), now()) == 1;
        if (event.reason() == ProcessingFailureReason.INSUFFICIENT_CONTENT
                && minutes.findByMeetingIdForUpdate(event.meetingId()).isEmpty()) {
            // UC-SUM-01 A2: biên bản rỗng để chủ trì tự viết (UC-SUM-03), chưa có phiên bản nào.
            minutes.save(newMinutes(meeting));
        }
        return changed;
    }

    @Override
    @Transactional
    public boolean summaryGenerated(SummaryGenerated event) {
        if (!claimer.claim(event)) return false;
        Meeting meeting = endedMeeting(event.meetingId());
        Minutes current = minutes.findByMeetingIdForUpdate(meeting.getId())
                .orElseGet(() -> minutes.save(newMinutes(meeting)));
        // Dedup thêm theo (meetingId, generation): message khác messageId nhưng cùng lần tạo (events.md).
        if (versions.existsByMinutesIdAndAiGeneration(current.getId(), event.generation())) return false;
        int number = current.getLatestVersionNumber() + 1;
        versions.save(MinutesVersion.fromAi(current.getId(), number, event.content(), event.generation(),
                event.jobId(), event.promptVersion(), now()));
        current.setLatestVersionNumber(number);
        return true;
    }

    /** Job AI chỉ có sau meeting.ended: cuộc họp không có hoặc chưa ENDED là message sai, vào DLQ ngay. */
    private Meeting endedMeeting(UUID meetingId) {
        Meeting meeting = meetings.findById(meetingId)
                .orElseThrow(() -> new InvalidEventException("Unknown meeting"));
        if (meeting.getStatus() != MeetingStatus.ENDED) {
            throw new InvalidEventException("Meeting is not ended");
        }
        return meeting;
    }

    /** expires_at là ended_at cộng minutes_retention_days; null là không tự xóa (C13). */
    private static Minutes newMinutes(Meeting meeting) {
        Integer days = meeting.getMinutesRetentionDays();
        Instant expiresAt = days == null ? null : meeting.getEndedAt().plus(Duration.ofDays(days));
        return new Minutes(UUID.randomUUID(), meeting.getId(), expiresAt);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
