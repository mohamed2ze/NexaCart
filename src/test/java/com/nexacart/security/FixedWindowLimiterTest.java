package com.nexacart.security;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class FixedWindowLimiterTest {

    @Test
    void capacityFailsClosedAndExpiredEntriesAreReclaimedWithoutSleeping() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(100));
        var limiter = new FixedWindowLimiter(clock, 2);
        assertThat(limiter.acquire("a", 2, 60)).isZero();
        assertThat(limiter.acquire("b", 2, 60)).isZero();
        assertThat(limiter.acquire("c", 2, 60)).isEqualTo(60);
        assertThat(limiter.acquire("a", 2, 60)).isZero();
        assertThat(limiter.acquire("a", 2, 60)).isEqualTo(60);
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(160));
        assertThat(limiter.acquire("c", 2, 60)).isZero();
        assertThat(limiter.acquire("a", 2, 60)).isZero();
    }

    @Test
    void retryAfterIsRemainingWindowNotAnewWindow() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(100));
        var limiter = new FixedWindowLimiter(clock, 2);
        assertThat(limiter.acquire("a", 1, 60)).isZero();
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(159));
        assertThat(limiter.acquire("a", 1, 60)).isEqualTo(1);
    }
}
