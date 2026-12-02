package com.nexacart.security;

import com.nexacart.common.exception.ApiException;
import com.nexacart.config.NexaCartProperties;
import org.springframework.stereotype.Component;

/**
 * All login attempts per normalized email, after DTO binding; never reads the servlet body.
 * Atomic admission counts successful and failed attempts alike, with no success reset, so
 * parallel attempts cannot race a check/failure update. Windows expire; state is per-JVM.
 */
@Component
public class LoginAttemptLimiter {

    private final NexaCartProperties properties;
    private final FixedWindowLimiter limiter = new FixedWindowLimiter();

    public LoginAttemptLimiter(NexaCartProperties properties) {
        this.properties = properties;
    }

    public void checkAllowed(String normalizedEmail) {
        var settings = properties.getRateLimit();
        if (!settings.isEnabled() || settings.getAccountMaxAttempts() == 0) {
            return;
        }
        long retryAfter = limiter.acquire(normalizedEmail,
                settings.getAccountMaxAttempts(), settings.getAccountWindowSeconds());
        if (retryAfter > 0) {
            throw ApiException.tooManyRequests("RATE_LIMIT_EXCEEDED",
                    "Too many login attempts. Try again later.", retryAfter);
        }
    }
}
