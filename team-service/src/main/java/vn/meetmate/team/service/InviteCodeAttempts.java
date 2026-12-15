package vn.meetmate.team.service;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.exception.BusinessException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/** UC-TEAM-03 E5: cửa sổ trượt theo tài khoản, chỉ ghi nhận lần nhập mã sai. */
@Component
public class InviteCodeAttempts {
    private static final Duration WINDOW = Duration.ofMinutes(10);
    private static final int LIMIT = 10;
    private final Clock clock;
    private final Map<UUID, Deque<Instant>> failures = new HashMap<>();

    public InviteCodeAttempts(Clock clock) { this.clock = clock; }

    public synchronized void check(UUID user) {
        var times = failures.get(user);
        if (times == null) return;
        Instant now = clock.instant();
        prune(times, now);
        if (times.isEmpty()) failures.remove(user);
        else if (times.size() >= LIMIT) {
            long seconds = Math.ceilDiv(Duration.between(now, times.getFirst().plus(WINDOW)).toNanos(), 1_000_000_000L);
            throw new BusinessException(ErrorCode.RATE_LIMITED, "Đã thử mã quá nhiều lần",
                    Map.of("retryAfterSeconds", seconds));
        }
    }

    public synchronized void failed(UUID user) {
        check(user);
        failures.computeIfAbsent(user, ignored -> new ArrayDeque<>()).addLast(clock.instant());
    }

    @Scheduled(fixedDelay = 600000)
    public synchronized void cleanup() {
        Instant now = clock.instant();
        failures.values().removeIf(times -> { prune(times, now); return times.isEmpty(); });
    }

    private static void prune(Deque<Instant> times, Instant now) {
        Instant cutoff = now.minus(WINDOW);
        while (!times.isEmpty() && !times.getFirst().isAfter(cutoff)) times.removeFirst();
    }
}
