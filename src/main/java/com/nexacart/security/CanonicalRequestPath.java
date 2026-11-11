package com.nexacart.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Canonicalizes a request URI for security decisions such as endpoint detection and
 * rate-limit key generation.
 *
 * <p>Canonicalization steps (in order):
 * <ol>
 *   <li>strip the raw servlet context path;</li>
 *   <li>split the raw path on {@code /};</li>
 *   <li>remove matrix/path parameters ({@code ;...}) from each raw segment before decoding,
 *       so an encoded {@code %3B} is not treated as a parameter separator;</li>
 *   <li>percent-decode each segment with URI path semantics (a {@code +} is a literal plus),
 *       never with {@code URLDecoder};</li>
 *   <li>reject paths whose decoding would change structure (a decoded {@code /}, {@code \},
 *       or NUL inside a segment, an undecodable sequence, or {@code ..} above the root) by
 *       returning {@code null};</li>
 *   <li>resolve {@code .} and {@code ..} segments and collapse duplicate slashes.</li>
 * </ol>
 *
 * <p>The result is intentionally a <em>superset</em> of Spring Security's routing semantics
 * ({@code PathPatternRequestMatcher} matches only the plain, percent-encoded, and
 * matrix-parameter forms, while duplicate slashes and dot segments are additionally rejected
 * by the default {@code StrictHttpFirewall}). Canonicalizing more aggressively than routing
 * can only over-count a client's own bucket; it can never let a request that reaches an auth
 * controller bypass the limiter. Equivalence with {@code PathPatternRequestMatcher} is pinned
 * by {@code AuthRateLimitFilterTest}.
 */
public final class CanonicalRequestPath {

    private CanonicalRequestPath() {
    }

    /**
     * @return the canonical application path starting with {@code /}, or {@code null} when the
     *         path cannot be canonicalized without changing its structure.
     */
    public static String of(HttpServletRequest request) {
        String raw = request.getRequestURI();
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && raw.startsWith(contextPath)) {
            raw = raw.substring(contextPath.length());
        }
        if (!raw.startsWith("/")) {
            return null;
        }
        List<String> canonical = new ArrayList<>();
        for (String rawSegment : raw.substring(1).split("/")) {
            String segment = stripMatrixParameters(rawSegment);
            try {
                segment = UriUtils.decode(segment, StandardCharsets.UTF_8);
            } catch (IllegalArgumentException ex) {
                return null;
            }
            if (segment.indexOf('/') >= 0 || segment.indexOf('\\') >= 0 || segment.indexOf('\0') >= 0) {
                return null;
            }
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (canonical.isEmpty()) {
                    return null;
                }
                canonical.removeLast();
                continue;
            }
            canonical.add(segment);
        }
        return "/" + String.join("/", canonical);
    }

    private static String stripMatrixParameters(String rawSegment) {
        int semicolon = rawSegment.indexOf(';');
        return semicolon < 0 ? rawSegment : rawSegment.substring(0, semicolon);
    }
}
