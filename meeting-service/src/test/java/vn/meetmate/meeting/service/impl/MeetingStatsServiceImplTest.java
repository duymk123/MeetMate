package vn.meetmate.meeting.service.impl;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import vn.meetmate.meeting.common.CaptureMode;
import vn.meetmate.meeting.common.MeetingStatus;
import vn.meetmate.meeting.common.StatsPeriod;
import vn.meetmate.meeting.dto.response.MeetingStatsResponse;
import vn.meetmate.meeting.repository.MeetingRepository;
import vn.meetmate.meeting.repository.MinutesRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** DUY-33: số cuộc họp, tổng phút, cuộc họp nhập, biên bản phát hành trong kỳ. */
class MeetingStatsServiceImplTest {
    private static final Instant NOW = Instant.parse("2026-12-16T10:00:00Z");

    private final MeetingRepository meetings = mock(MeetingRepository.class);
    private final MinutesRepository minutes = mock(MinutesRepository.class);

    @Test
    void countsEndedMeetingsByCaptureModeAndSumsMinutes() {
        Instant from = NOW.minusSeconds(7L * 24 * 3600);
        when(meetings.findEndedSince(from)).thenReturn(List.of(
                row(CaptureMode.PER_DEVICE, "2026-12-15T02:00:00Z", "2026-12-15T03:00:30Z"),
                row(CaptureMode.PER_DEVICE, "2026-12-14T02:00:00Z", "2026-12-14T02:45:00Z"),
                row(CaptureMode.IMPORT, "2026-12-13T02:00:00Z", "2026-12-13T02:30:00Z")));
        when(minutes.countByPublishedAtGreaterThanEqual(from)).thenReturn(2L);

        MeetingStatsResponse stats = service().stats(StatsPeriod.DAYS_7);

        assertThat(stats.period()).isEqualTo(StatsPeriod.DAYS_7);
        assertThat(stats.meetingsHeld()).isEqualTo(3);
        assertThat(stats.totalMinutes()).isEqualTo(135);
        assertThat(stats.importedMeetings()).isEqualTo(1);
        assertThat(stats.minutesPublished()).isEqualTo(2);
        assertThat(stats.byCaptureMode()).containsExactly(
                org.assertj.core.api.Assertions.entry("PER_DEVICE", 2L),
                org.assertj.core.api.Assertions.entry("HOST_LOOPBACK", 0L),
                org.assertj.core.api.Assertions.entry("ROOM", 0L),
                org.assertj.core.api.Assertions.entry("IMPORT", 1L));
    }

    @Test
    void countsCurrentStatusesOfMeetingsCreatedInPeriodIndependentlyOfEndDate() {
        Instant from = NOW.minusSeconds(30L * 24 * 3600);
        when(meetings.countCreatedByStatus(from, NOW)).thenReturn(List.of(
                new Object[]{MeetingStatus.CANCELLED, 2L},
                new Object[]{MeetingStatus.LIVE, 1L},
                new Object[]{MeetingStatus.SCHEDULED, 3L}));
        MeetingStatsResponse stats = service().stats(StatsPeriod.DAYS_30);
        assertThat(stats.meetingsHeld()).isZero();
        assertThat(stats.byStatus()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "SCHEDULED", 3L, "LIVE", 1L, "PAUSED", 0L, "ENDED", 0L, "CANCELLED", 2L));
    }

    @Test
    void emptyPeriodIsAllZero() {
        when(meetings.findEndedSince(any())).thenReturn(List.of());

        MeetingStatsResponse stats = service().stats(StatsPeriod.DAYS_90);

        assertThat(stats.meetingsHeld()).isZero();
        assertThat(stats.totalMinutes()).isZero();
        assertThat(stats.importedMeetings()).isZero();
        assertThat(stats.byStatus().values()).hasSize(5).containsOnly(0L);
    }

    private MeetingStatsServiceImpl service() {
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        return new MeetingStatsServiceImpl(meetings, minutes, Clock.fixed(NOW, ZoneOffset.UTC), transactions);
    }

    private static Object[] row(CaptureMode mode, String started, String ended) {
        return new Object[]{mode, Instant.parse(started), Instant.parse(ended)};
    }
}
