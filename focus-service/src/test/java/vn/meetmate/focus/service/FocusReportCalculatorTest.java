package vn.meetmate.focus.service;

import org.junit.jupiter.api.Test;
import vn.meetmate.focus.common.SignalType;
import vn.meetmate.focus.service.FocusReportCalculator.Distraction;
import vn.meetmate.focus.service.FocusReportCalculator.Interval;
import vn.meetmate.focus.service.FocusReportCalculator.WarningSpan;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Kiểm theo mục "Tỉ lệ tập trung" của docs/architecture/focus-engine.md. Mốc tính bằng giây từ đầu cuộc họp. */
class FocusReportCalculatorTest {
    private static final Instant START = Instant.parse("2026-12-15T03:00:00Z");

    private static Interval seconds(long from, long to) {
        return new Interval(START.plusSeconds(from), START.plusSeconds(to));
    }

    private static WarningSpan warning(SignalType signal, long from, long to) {
        return new WarningSpan(signal, seconds(from, to));
    }

    @Test
    void overlappingSignalsAreCountedOnceInTheRatio() {
        // Ví dụ trong tài liệu: 3000 giây, S1 260 giây và S4 600 giây chồng nhau 100 giây, tỉ lệ 0,747.
        Distraction result = FocusReportCalculator.distraction(List.of(seconds(0, 3000)), 3000, List.of(
                warning(SignalType.S1_OFF_MEETING_APP, 100, 360), warning(SignalType.S4_IDLE_SILENT, 260, 860)));

        assertThat(result.focusRatio()).isEqualByComparingTo("0.747");
        assertThat(result.distractedSeconds()).isEqualTo(
                Map.of(SignalType.S1_OFF_MEETING_APP, 260, SignalType.S4_IDLE_SILENT, 600));
        assertThat(result.warningCounts()).isEqualTo(
                Map.of(SignalType.S1_OFF_MEETING_APP, 1, SignalType.S4_IDLE_SILENT, 1));
    }

    @Test
    void warningInsideAnotherDoesNotShortenTheCoveredTime() {
        Distraction result = FocusReportCalculator.distraction(List.of(seconds(0, 1000)), 1000, List.of(
                warning(SignalType.S4_IDLE_SILENT, 0, 500), warning(SignalType.S1_OFF_MEETING_APP, 100, 200),
                warning(SignalType.S1_OFF_MEETING_APP, 400, 600)));

        assertThat(result.focusRatio()).isEqualByComparingTo("0.400");
        assertThat(result.warningCounts()).containsEntry(SignalType.S1_OFF_MEETING_APP, 2);
        assertThat(result.distractedSeconds()).containsEntry(SignalType.S1_OFF_MEETING_APP, 300);
    }

    @Test
    void pausesAreCutOutOfTheMonitoredTime() {
        List<Interval> monitored = FocusReportCalculator.monitored(seconds(100, 1000),
                List.of(seconds(0, 200), seconds(400, 500), seconds(450, 600), seconds(900, 1200), seconds(700, 700)));
        assertThat(monitored).containsExactly(seconds(200, 400), seconds(600, 900));

        Distraction result = FocusReportCalculator.distraction(monitored, 500,
                List.of(warning(SignalType.S1_OFF_MEETING_APP, 350, 650)));
        assertThat(result.distractedSeconds()).containsEntry(SignalType.S1_OFF_MEETING_APP, 100);
        assertThat(result.focusRatio()).isEqualByComparingTo("0.800");
    }

    @Test
    void pauseCoveringTheWholeSessionLeavesNothing() {
        assertThat(FocusReportCalculator.monitored(seconds(100, 200), List.of(seconds(0, 300)))).isEmpty();
        assertThat(FocusReportCalculator.monitored(seconds(100, 100), List.of())).isEmpty();
    }

    @Test
    void ratioIsOneWithoutWarningsAndNeverNegative() {
        assertThat(FocusReportCalculator.distraction(List.of(seconds(0, 60)), 60, List.of()).focusRatio())
                .isEqualByComparingTo("1");
        // monitored_seconds làm tròn xuống: 10,9 giây lưu thành 10.
        Interval partial = new Interval(START, START.plusMillis(10_900));
        assertThat(FocusReportCalculator.distraction(List.of(partial), 10,
                List.of(new WarningSpan(SignalType.S1_OFF_MEETING_APP, partial))).focusRatio())
                .isEqualByComparingTo("0");
    }
}
