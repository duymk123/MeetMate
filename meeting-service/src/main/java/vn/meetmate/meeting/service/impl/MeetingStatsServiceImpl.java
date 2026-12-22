package vn.meetmate.meeting.service.impl;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.StatsPeriod;
import vn.meetmate.meeting.dto.response.MeetingStatsResponse;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;
import vn.meetmate.meeting.service.MeetingStatsService;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Cách đếm theo bản luồng DUY-33. meetingsHeld: cuộc họp ENDED có ended_at trong kỳ, mọi chế độ thu âm.
 * totalMinutes: tổng ended_at trừ started_at, làm tròn xuống phút. importedMeetings: phần IMPORT.
 * minutesPublished: biên bản có published_at trong kỳ. byCaptureMode đủ bốn chế độ, chế độ không có là 0.
 */
@Service
public class MeetingStatsServiceImpl implements MeetingStatsService {

    private final MeetingRepository meetings;
    private final MinutesRepository minutes;
    private final Clock clock;
    private final TransactionTemplate readTx;

    public MeetingStatsServiceImpl(MeetingRepository meetings, MinutesRepository minutes, Clock clock,
                                   PlatformTransactionManager transactionManager) {
        this.meetings = meetings;
        this.minutes = minutes;
        this.clock = clock;
        this.readTx = new TransactionTemplate(transactionManager);
        this.readTx.setReadOnly(true);
    }

    @Override
    public MeetingStatsResponse stats(StatsPeriod period) {
        Instant now = clock.instant();
        Instant from = period.since(now);
        return readTx.execute(status -> {
            Map<String, Long> byStatus = new LinkedHashMap<>();
            for (MeetingStatus state : MeetingStatus.values()) {
                byStatus.put(state.name(), 0L);
            }
            for (Object[] row : meetings.countCreatedByStatus(from, now)) {
                byStatus.put(((MeetingStatus) row[0]).name(), ((Number) row[1]).longValue());
            }
            Map<String, Long> byMode = new LinkedHashMap<>();
            for (CaptureMode mode : CaptureMode.values()) {
                byMode.put(mode.name(), 0L);
            }
            long held = 0;
            long seconds = 0;
            for (Object[] row : meetings.findEndedSince(from)) {
                held++;
                byMode.merge(((CaptureMode) row[0]).name(), 1L, Long::sum);
                Instant startedAt = (Instant) row[1];
                Instant endedAt = (Instant) row[2];
                if (startedAt != null && endedAt != null && endedAt.isAfter(startedAt)) {
                    seconds += Duration.between(startedAt, endedAt).toSeconds();
                }
            }
            return new MeetingStatsResponse(period, held, seconds / 60, byMode.get(CaptureMode.IMPORT.name()),
                    minutes.countByPublishedAtGreaterThanEqual(from), byMode, byStatus);
        });
    }
}
