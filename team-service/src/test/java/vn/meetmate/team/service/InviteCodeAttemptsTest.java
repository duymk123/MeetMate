package vn.meetmate.team.service;

import org.junit.jupiter.api.Test;
import vn.meetmate.team.common.ErrorCode;
import vn.meetmate.team.exception.BusinessException;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InviteCodeAttemptsTest {
    @Test
    void rollingWindowFreesOnlyTheAttemptsWhichHaveExpired() {
        Clock clock = mock(Clock.class);
        Instant start = Instant.parse("2026-12-14T10:00:00Z");
        when(clock.instant()).thenReturn(start);
        var limiter = new InviteCodeAttempts(clock);
        UUID account = UUID.randomUUID();
        limiter.failed(account);
        when(clock.instant()).thenReturn(start.plusSeconds(60));
        for (int i = 0; i < 9; i++) limiter.failed(account);
        assertThatThrownBy(() -> limiter.check(account)).isInstanceOfSatisfying(BusinessException.class, e -> {
            assertThat(e.getErrorCode()).isEqualTo(ErrorCode.RATE_LIMITED);
            assertThat(e.getExtra()).containsEntry("retryAfterSeconds", 540L);
        });
        when(clock.instant()).thenReturn(start.plusSeconds(600));
        limiter.failed(account);
        assertThatThrownBy(() -> limiter.check(account)).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getExtra()).containsEntry("retryAfterSeconds", 60L));
        when(clock.instant()).thenReturn(start.plusSeconds(1200));
        limiter.cleanup();
        assertThatCode(() -> limiter.check(account)).doesNotThrowAnyException();
    }
}
