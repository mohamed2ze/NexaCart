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

/**
 * Fixed-window limiter for the public authentication endpoints.
 *
 * <p>Endpoint detection and the bucket key both use {@link CanonicalRequestPath}, so the
 * plain, percent-encoded, and matrix-parameter spellings of an endpoint share one bucket.
 * The bucket key is {@code remoteAddr + ":" + canonicalPath}; login and register therefore
 * stay in separate buckets. The client address is the servlet {@code getRemoteAddr()}:
 * {@code X-Forwarded-For} is never parsed here. Only the servlet container's explicitly
 * configured trusted proxy may rewrite the client address.
 *
 * <p>Per-JVM state: a multi-instance deployment needs shared storage or a gateway limiter.
 */
@Component
public class AuthRateLimitFilter extends OncePerRequestFilter {

    private final NexaCartProperties properties;
    private final FixedWindowLimiter limiter = new FixedWindowLimiter();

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
        String key = request.getRemoteAddr() + ":" + endpoint.canonicalPath();
        var rateLimit = properties.getRateLimit();
        long retryAfter = limiter.acquire(key, rateLimit.getMaxAttempts(), rateLimit.getWindowSeconds());
        if (retryAfter > 0) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.setHeader("Retry-After", String.valueOf(retryAfter));
            String path = endpoint.canonicalPath();
            response.getWriter().write("""
                    {"timestamp":"%s","status":429,"error":"Too Many Requests","code":"RATE_LIMIT_EXCEEDED",\
                    "message":"Too many authentication attempts. Try again later.","path":"%s","fieldErrors":null}
                    """.strip().formatted(Instant.now(), path));
            return;
        }

        filterChain.doFilter(request, response);
    }

}
