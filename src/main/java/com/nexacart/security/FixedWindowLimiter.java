package com.nexacart.security;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;

/** Bounded per-JVM state. At capacity, reject new keys rather than evict active protection. */
final class FixedWindowLimiter {

    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    private final int capacity;
    private long lastCleanup;

    FixedWindowLimiter() {
        this(Clock.systemUTC(), 10_000);
    }

    FixedWindowLimiter(Clock clock, int capacity) {
        this.clock = clock;
        this.capacity = capacity;
    }

    /** @return zero if admitted, otherwise seconds until retry (including capacity exhaustion). */
    synchronized long acquire(String key, int maxAttempts, long windowSeconds) {
        if (maxAttempts < 1 || windowSeconds < 1) {
            throw new IllegalStateException("Rate-limit attempts and window must be positive");
        }
        long now = clock.instant().getEpochSecond();
        if (now != lastCleanup || windows.size() == capacity) {
            windows.values().removeIf(window -> now - window.start >= windowSeconds);
            lastCleanup = now;
        }
        Window window = windows.get(key);
        if (window == null) {
            if (windows.size() == capacity) {
                return windowSeconds;
            }
            windows.put(key, new Window(now));
            return 0;
        }
        if (window.count >= maxAttempts) {
            return Math.max(1, windowSeconds - (now - window.start));
        }
        window.count++;
        return 0;
    }

    private static final class Window {
        private final long start;
        private int count = 1;

        private Window(long start) {
            this.start = start;
        }
    }
}
