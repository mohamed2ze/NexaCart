package com.nexacart.security;

import com.nexacart.common.exception.ApiException;
import com.nexacart.config.NexaCartProperties;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed-window limiter for failed login attempts, keyed by the normalized email (the same
 * trim/lowercase normalization {@code AuthService} applies). Runs after DTO binding inside
 * the login service, so the servlet rate-limit filter never has to consume a request body.
 *
 * <p>Semantics:
 * <ul>
 *   <li>only <em>failed</em> attempts are counted (unknown email, wrong password, or a
 *       disabled account); a blocked attempt is not counted again;</li>
 *   <li>a successful login clears the window for that account;</li>
 *   <li>the window resets naturally when it expires.</li>
 * </ul>
 *
 * <p>Enforced together with the per-IP limiter: the IP limiter slows down distributed
 * spraying, this limiter slows down targeted guessing of one account. Per-JVM state only;
 * a multi-instance deployment needs shared storage or a gateway limiter. Passwords and raw
 * credentials are never logged here.
 */
@Component
public class LoginAttemptLimiter {

    private static final int MAX_TRACKED_ACCOUNTS = 10_000;

    private final NexaCartProperties properties;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public LoginAttemptLimiter(NexaCartProperties properties) {
        this.properties = properties;
    }

    /**
     * @throws ApiException {@code 429 RATE_LIMIT_EXCEEDED} when the account has exhausted its
     *                      failed-attempt window.
     */
    public void checkAllowed(String normalizedEmail) {
        if (!isEnabled()) {
            return;
        }
        long now = Instant.now().getEpochSecond();
        long windowSeconds = properties.getRateLimit().getAccountWindowSeconds();
        Window window = windows.get(normalizedEmail);
        if (window != null
                && now - window.windowStart < windowSeconds
                && window.failures.get() >= properties.getRateLimit().getAccountMaxAttempts()) {
            long retryAfter = windowSeconds - (now - window.windowStart);
            throw ApiException.tooManyRequests(
                    "RATE_LIMIT_EXCEEDED",
                    "Too many failed login attempts for this account. Try again later.",
                    Math.max(retryAfter, 1)
            );
        }
    }

    public void recordFailure(String normalizedEmail) {
        if (!isEnabled()) {
            return;
        }
        long now = Instant.now().getEpochSecond();
        long windowSeconds = properties.getRateLimit().getAccountWindowSeconds();
        windows.compute(normalizedEmail, (ignored, existing) -> {
            if (existing == null || now - existing.windowStart >= windowSeconds) {
                return new Window(now, new AtomicInteger(1));
            }
            existing.failures.incrementAndGet();
            return existing;
        });
        if (windows.size() > MAX_TRACKED_ACCOUNTS) {
            windows.entrySet().removeIf(entry -> now - entry.getValue().windowStart >= windowSeconds);
        }
    }

    public void recordSuccess(String normalizedEmail) {
        windows.remove(normalizedEmail);
    }

    private boolean isEnabled() {
        NexaCartProperties.RateLimit rateLimit = properties.getRateLimit();
        return rateLimit.isEnabled() && rateLimit.getAccountMaxAttempts() > 0;
    }

    private static final class Window {
        private final long windowStart;
        private final AtomicInteger failures;

        private Window(long windowStart, AtomicInteger failures) {
            this.windowStart = windowStart;
            this.failures = failures;
        }
    }
}
