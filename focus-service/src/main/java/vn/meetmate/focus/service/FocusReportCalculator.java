package vn.meetmate.focus.service;

import vn.meetmate.focus.common.SignalType;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Công thức báo cáo tập trung của một người (docs/architecture/focus-engine.md, mục "Tỉ lệ tập trung"). Hàm thuần,
 * không đọc DB. Bên gọi bỏ cảnh báo DISMISSED trước khi truyền vào.
 */
public final class FocusReportCalculator {

    /** Khoảng thời gian [start, end). */
    public record Interval(Instant start, Instant end) {
        boolean isEmpty() {
            return !start.isBefore(end);
        }

        public boolean contains(Instant at) {
            return !at.isBefore(start) && at.isBefore(end);
        }

        long millis() {
            return Duration.between(start, end).toMillis();
        }
    }

    /** Một cảnh báo từ lúc tín hiệu bắt đầu tới lúc kết thúc. */
    public record WarningSpan(SignalType signal, Interval interval) {
    }

    /** Phần của báo cáo phụ thuộc vào cảnh báo. Map chỉ có khóa của tín hiệu có cảnh báo. */
    public record Distraction(Map<SignalType, Integer> warningCounts, Map<SignalType, Integer> distractedSeconds,
                              BigDecimal focusRatio) {
    }

    private FocusReportCalculator() {
    }

    /**
     * Phần còn lại của span sau khi bỏ các khoảng gaps. Khoảng được giám sát là khoảng phiên bỏ khoảng tự tạm dừng,
     * rời phòng và khoảng cuộc họp PAUSED.
     */
    public static List<Interval> subtract(Interval span, List<Interval> gaps) {
        List<Interval> result = span.isEmpty() ? List.of() : List.of(span);
        for (Interval gap : gaps) {
            if (gap.isEmpty()) {
                continue;
            }
            List<Interval> next = new ArrayList<>();
            for (Interval part : result) {
                addIfPresent(next, new Interval(part.start(), min(part.end(), gap.start())));
                addIfPresent(next, new Interval(max(part.start(), gap.end()), part.end()));
            }
            result = next;
        }
        return result;
    }

    /** Phần chung của hai khoảng; rỗng khi chúng không chạm nhau. */
    public static Interval intersect(Interval a, Interval b) {
        return new Interval(max(a.start(), b.start()), min(a.end(), b.end()));
    }

    /** Tổng độ dài các khoảng không chồng nhau, làm tròn xuống giây. */
    public static int seconds(List<Interval> intervals) {
        return Math.toIntExact(intervals.stream().mapToLong(Interval::millis).sum() / 1000);
    }

    /** @param monitoredSeconds lớn hơn 0: người không có giây nào được giám sát không có dòng báo cáo */
    public static Distraction distraction(List<Interval> monitored, int monitoredSeconds, List<WarningSpan> warnings) {
        Map<SignalType, Integer> counts = new EnumMap<>(SignalType.class);
        Map<SignalType, Long> millis = new EnumMap<>(SignalType.class);
        List<Interval> distracted = new ArrayList<>();
        for (WarningSpan warning : warnings) {
            counts.merge(warning.signal(), 1, Integer::sum);
            long length = 0;
            for (Interval part : monitored) {
                Interval overlap = intersect(part, warning.interval());
                if (!overlap.isEmpty()) {
                    distracted.add(overlap);
                    length += overlap.millis();
                }
            }
            millis.merge(warning.signal(), length, Long::sum);
        }
        Map<SignalType, Integer> seconds = new EnumMap<>(SignalType.class);
        millis.forEach((signal, length) -> seconds.put(signal, Math.toIntExact(length / 1000)));
        return new Distraction(counts, seconds, ratio(monitoredSeconds * 1000L, unionMillis(distracted)));
    }

    /** monitoredSeconds đã làm tròn xuống giây nên phần mất tập trung có thể dài hơn chưa tới một giây: chặn ở 0. */
    private static BigDecimal ratio(long monitoredMillis, long distractedMillis) {
        return BigDecimal.valueOf(Math.max(0, monitoredMillis - distractedMillis))
                .divide(BigDecimal.valueOf(monitoredMillis), 3, RoundingMode.HALF_UP);
    }

    /** Độ dài phần hợp: S1 và S4 chồng lên nhau chỉ tính một lần. */
    private static long unionMillis(List<Interval> intervals) {
        List<Interval> sorted = intervals.stream().sorted(Comparator.comparing(Interval::start)).toList();
        long total = 0;
        Instant coveredUntil = Instant.MIN;
        for (Interval interval : sorted) {
            Interval added = new Interval(max(interval.start(), coveredUntil), interval.end());
            if (!added.isEmpty()) {
                total += added.millis();
                coveredUntil = added.end();
            }
        }
        return total;
    }

    private static void addIfPresent(List<Interval> target, Interval interval) {
        if (!interval.isEmpty()) {
            target.add(interval);
        }
    }

    private static Instant min(Instant a, Instant b) {
        return a.isBefore(b) ? a : b;
    }

    private static Instant max(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }
}
