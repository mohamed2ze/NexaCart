package com.nexacart.security;

import com.nexacart.common.exception.ApiException;
import com.nexacart.config.NexaCartProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {

    @Test
    void blocksLoginAfterConfiguredFailedAttemptsAndReportsRetryAfter() {
        LoginAttemptLimiter limiter = limiter(3, 900);

        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.checkAllowed("victim@example.com")).doesNotThrowAnyException();
            limiter.recordFailure("victim@example.com");
        }

        assertThatThrownBy(() -> limiter.checkAllowed("victim@example.com"))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Too many failed login attempts")
                .extracting("retryAfterSeconds")
                .isEqualTo(900L);
    }

    @Test
    void successResetsTheWindow() {
        LoginAttemptLimiter limiter = limiter(3, 900);

        limiter.recordFailure("victim@example.com");
        limiter.recordFailure("victim@example.com");
        limiter.recordSuccess("victim@example.com");

        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.checkAllowed("victim@example.com")).doesNotThrowAnyException();
            limiter.recordFailure("victim@example.com");
        }
        assertThatThrownBy(() -> limiter.checkAllowed("victim@example.com"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void accountsAreTrackedIndependently() {
        LoginAttemptLimiter limiter = limiter(1, 900);

        limiter.recordFailure("first@example.com");

        assertThatCode(() -> limiter.checkAllowed("second@example.com")).doesNotThrowAnyException();
        assertThatThrownBy(() -> limiter.checkAllowed("first@example.com"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void disabledWhenRateLimitingIsOffOrAccountAttemptsAreZero() {
        NexaCartProperties off = new NexaCartProperties();
        off.getRateLimit().setEnabled(false);
        off.getRateLimit().setAccountMaxAttempts(1);
        LoginAttemptLimiter disabledLimiter = new LoginAttemptLimiter(off);
        disabledLimiter.recordFailure("anyone@example.com");
        assertThatCode(() -> disabledLimiter.checkAllowed("anyone@example.com")).doesNotThrowAnyException();

        LoginAttemptLimiter zeroAttempts = limiter(0, 900);
        zeroAttempts.recordFailure("anyone@example.com");
        assertThatCode(() -> zeroAttempts.checkAllowed("anyone@example.com")).doesNotThrowAnyException();
    }

    private LoginAttemptLimiter limiter(int accountMaxAttempts, long windowSeconds) {
        NexaCartProperties properties = new NexaCartProperties();
        properties.getRateLimit().setEnabled(true);
        properties.getRateLimit().setAccountMaxAttempts(accountMaxAttempts);
        properties.getRateLimit().setAccountWindowSeconds(windowSeconds);
        return new LoginAttemptLimiter(properties);
    }
}
