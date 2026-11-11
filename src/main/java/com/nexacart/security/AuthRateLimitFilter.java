package com.nexacart.security;

import com.nexacart.config.NexaCartProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Fixed-window limiter for the public authentication endpoints.
 *
 * <p>Endpoint detection and the bucket key both use {@link CanonicalRequestPath}, so the
 * plain, percent-encoded, and matrix-parameter spellings of an endpoint share one bucket.
 * The bucket key is {@code remoteAddr + ":" + canonicalPath}; login and register therefore
 * stay in separate buckets. The client address is the servlet {@code getRemoteAddr()}:
 * {@code X-Forwarded-For} is deliberately not honored because no trusted-proxy
 * configuration exists (an untrusted header would let attackers pick their own bucket).
 *
 * <p>Per-JVM state: a multi-instance deployment needs shared storage or a gateway limiter.
 */
@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private static final int MAX_TRACKED_WINDOWS = 10_000;

    private final NexaCartProperties properties;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public AuthRateLimitFilter(NexaCartProperties properties) {
        this.properties = properties;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.getRateLimit().isEnabled()) {
            return true;
        }
        return AuthEndpoint.resolve(request).isEmpty();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        AuthEndpoint endpoint = AuthEndpoint.resolve(request).orElse(null);
        if (endpoint == null) {
            filterChain.doFilter(request, response);
            return;
        }
        int maxAttempts = properties.getRateLimit().getMaxAttempts();
        long windowSeconds = properties.getRateLimit().getWindowSeconds();
        long now = Instant.now().getEpochSecond();
        // The canonical path is the endpoint's canonical spelling for every matched request;
        // the fallback covers a defensive mismatch without ever disabling the limiter.
        String canonicalPath = CanonicalRequestPath.of(request);
        String key = request.getRemoteAddr() + ":" + (
                canonicalPath == null ? endpoint.canonicalPath() : canonicalPath
        );

        Window window = windows.compute(key, (ignored, existing) -> {
            if (existing == null || now - existing.windowStart >= windowSeconds) {
                return new Window(now, new AtomicInteger(1));
            }
            existing.count.incrementAndGet();
            return existing;
        });

        if (windows.size() > MAX_TRACKED_WINDOWS) {
            windows.entrySet().removeIf(entry -> now - entry.getValue().windowStart >= windowSeconds);
        }

        if (window.count.get() > maxAttempts) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader("Retry-After", String.valueOf(windowSeconds));
            String path = endpoint.canonicalPath().replace("\\", "\\\\").replace("\"", "\\\"");
            response.getWriter().write("""
                    {"timestamp":"%s","status":429,"error":"Too Many Requests","code":"RATE_LIMIT_EXCEEDED","message":"Too many authentication attempts. Try again later.","path":"%s","fieldErrors":null}
                    """.formatted(Instant.now(), path));
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static final class Window {
        private final long windowStart;
        private final AtomicInteger count;

        private Window(long windowStart, AtomicInteger count) {
            this.windowStart = windowStart;
            this.count = count;
        }
    }
}
