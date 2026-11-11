package com.nexacart.security;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Arrays;
import java.util.Optional;

/**
 * The public authentication endpoints guarded by the rate limiter, identified through
 * {@link CanonicalRequestPath}: a request belongs to an endpoint when its canonical path is
 * exactly the endpoint's canonical path and its method is POST. Login and register keep
 * separate rate-limit buckets because the canonical path is part of the bucket key.
 */
public enum AuthEndpoint {

    LOGIN("/api/v1/auth/login"),
    REGISTER("/api/v1/auth/register");

    private final String canonicalPath;

    AuthEndpoint(String canonicalPath) {
        this.canonicalPath = canonicalPath;
    }

    public String canonicalPath() {
        return canonicalPath;
    }

    public static Optional<AuthEndpoint> resolve(HttpServletRequest request) {
        if (!"POST".equals(request.getMethod())) {
            return Optional.empty();
        }
        String canonicalPath = CanonicalRequestPath.of(request);
        if (canonicalPath == null) {
            return Optional.empty();
        }
        return Arrays.stream(values())
                .filter(endpoint -> endpoint.canonicalPath.equals(canonicalPath))
                .findFirst();
    }
}
