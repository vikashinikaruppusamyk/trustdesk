package com.trustdesk.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.trustdesk.MutableClock;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class AiRateLimiterTest {

    private final MutableClock clock = new MutableClock("2026-07-01T10:00:00Z");

    @Test
    void limitsEachUserSeparatelyWithinOneMinute() {
        var limiter = new AiRateLimiter(2, clock);
        assertThat(limiter.tryAcquire("agent")).isZero();
        assertThat(limiter.tryAcquire("agent")).isZero();
        assertThat(limiter.tryAcquire("agent")).isEqualTo(60);
        assertThat(limiter.tryAcquire("manager")).as("another user has their own window").isZero();
    }

    @Test
    void windowSlides() {
        var limiter = new AiRateLimiter(1, clock);
        assertThat(limiter.tryAcquire("agent")).isZero();
        clock.advance(Duration.ofSeconds(45));
        assertThat(limiter.tryAcquire("agent")).isEqualTo(15);
        clock.advance(Duration.ofSeconds(15));
        assertThat(limiter.tryAcquire("agent")).isZero();
    }
}
