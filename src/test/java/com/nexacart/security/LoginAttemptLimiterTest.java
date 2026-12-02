package com.nexacart.security;

import com.nexacart.common.exception.ApiException;
import com.nexacart.config.NexaCartProperties;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoginAttemptLimiterTest {

    @Test
    void atomicallyCountsAllAttemptsWithNoSuccessReset() {
        var properties = new NexaCartProperties();
        properties.getRateLimit().setAccountMaxAttempts(2);
        var limiter = new LoginAttemptLimiter(properties);
        limiter.checkAllowed("victim@example.com");
        limiter.checkAllowed("victim@example.com");
        assertThatThrownBy(() -> limiter.checkAllowed("victim@example.com"))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("RATE_LIMIT_EXCEEDED");
                    assertThat(error.getRetryAfterSeconds()).isBetween(1L, 900L);
                });
        assertThatCode(() -> limiter.checkAllowed("other@example.com")).doesNotThrowAnyException();
    }

    @Test
    void rateLimitingCanBeDisabledOrOnlyAccountLimitingDisabled() {
        var properties = new NexaCartProperties();
        properties.getRateLimit().setEnabled(false);
        var limiter = new LoginAttemptLimiter(properties);
        for (int i = 0; i < 20; i++) {
            limiter.checkAllowed("victim@example.com");
        }
        properties.getRateLimit().setEnabled(true);
        properties.getRateLimit().setAccountMaxAttempts(0);
        for (int i = 0; i < 20; i++) {
            limiter.checkAllowed("victim@example.com");
        }
    }
}
