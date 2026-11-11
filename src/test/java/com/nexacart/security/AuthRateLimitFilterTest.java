package com.nexacart.security;

import com.nexacart.config.NexaCartProperties;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class AuthRateLimitFilterTest {

    @Test
    void blocksRequestsBeyondTheConfiguredWindowLimit() throws Exception {
        AuthRateLimitFilter filter = filter(2, 60);

        assertThat(post(filter, "/api/v1/auth/login").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/v1/auth/login").getStatus()).isEqualTo(200);

        MockHttpServletResponse blocked = post(filter, "/api/v1/auth/login");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("60");
    }

    @Test
    void percentEncodedLoginPathsShareTheBucketWithThePlainPath() throws Exception {
        AuthRateLimitFilter filter = filter(2, 60);

        assertThat(post(filter, "/api/v1/auth/login").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/v1/%61uth/login").getStatus()).isEqualTo(200);

        MockHttpServletResponse blocked = post(filter, "/api/v1/auth/%6Cogin");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");
        assertThat(blocked.getHeader("Retry-After")).isEqualTo("60");
    }

    @Test
    void percentEncodedRegisterPathIsLimited() throws Exception {
        AuthRateLimitFilter filter = filter(1, 60);

        assertThat(post(filter, "/api/v1/auth/%72egister").getStatus()).isEqualTo(200);

        MockHttpServletResponse plainBlocked = post(filter, "/api/v1/auth/register");
        assertThat(plainBlocked.getStatus()).isEqualTo(429);
        assertThat(plainBlocked.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");

        MockHttpServletResponse encodedBlocked = post(filter, "/api/v1/auth/regist%65r");
        assertThat(encodedBlocked.getStatus()).isEqualTo(429);
    }

    @Test
    void loginAndRegisterUseSeparateBuckets() throws Exception {
        AuthRateLimitFilter filter = filter(1, 60);

        assertThat(post(filter, "/api/v1/auth/login").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/v1/auth/login").getStatus()).isEqualTo(429);

        assertThat(post(filter, "/api/v1/auth/register").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/v1/auth/register").getStatus()).isEqualTo(429);
    }

    @Test
    void matrixParametersDoNotCreateSeparateBuckets() throws Exception {
        AuthRateLimitFilter filter = filter(2, 60);

        assertThat(post(filter, "/api/v1/auth/login;jsessionid=abc123").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/v1/auth/login").getStatus()).isEqualTo(200);

        assertThat(post(filter, "/api/v1/auth/login;jsessionid=other").getStatus()).isEqualTo(429);
    }

    @Test
    void normalizedVariantsShareTheLoginBucket() throws Exception {
        AuthRateLimitFilter filter = filter(2, 60);

        assertThat(post(filter, "/api/v1/auth/./login").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/v1/x/../auth/login").getStatus()).isEqualTo(200);
        assertThat(post(filter, "/api/v1//auth/login").getStatus()).isEqualTo(429);

        MockHttpServletResponse blocked = post(filter, "/api/v1/auth/login");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getContentAsString()).contains("RATE_LIMIT_EXCEEDED");
    }

    @Test
    void ignoresUnrelatedEndpoints() throws Exception {
        AuthRateLimitFilter filter = filter(1, 60);

        MockHttpServletRequest products = new MockHttpServletRequest("GET", "/api/v1/products");
        MockHttpServletResponse productsResponse = new MockHttpServletResponse();
        filter.doFilter(products, productsResponse, new MockFilterChain());
        assertThat(productsResponse.getStatus()).isEqualTo(200);

        MockHttpServletRequest orders = new MockHttpServletRequest("POST", "/api/v1/orders");
        MockHttpServletResponse ordersResponse = new MockHttpServletResponse();
        filter.doFilter(orders, ordersResponse, new MockFilterChain());
        assertThat(ordersResponse.getStatus()).isEqualTo(200);

        MockHttpServletRequest otherAuthAction = new MockHttpServletRequest("POST", "/api/v1/auth/logout");
        MockHttpServletResponse logoutResponse = new MockHttpServletResponse();
        filter.doFilter(otherAuthAction, logoutResponse, new MockFilterChain());
        assertThat(logoutResponse.getStatus()).isEqualTo(200);

        MockHttpServletRequest encodedUnrelated = new MockHttpServletRequest("POST", "/api/v1/%61uth/logout");
        MockHttpServletResponse encodedResponse = new MockHttpServletResponse();
        filter.doFilter(encodedUnrelated, encodedResponse, new MockFilterChain());
        assertThat(encodedResponse.getStatus()).isEqualTo(200);
    }

    @Test
    void nonPostRequestsAreNotLimited() throws Exception {
        AuthRateLimitFilter filter = filter(1, 60);

        MockHttpServletRequest get = new MockHttpServletRequest("GET", "/api/v1/auth/login");
        get.setRemoteAddr("127.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(get, response, new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void encodedPathThatCannotChangeStructureIsNotAnAuthEndpoint() throws Exception {
        AuthRateLimitFilter filter = filter(1, 60);

        // %2F stays inside one segment: it can never match the four-segment auth pattern.
        MockHttpServletResponse response = post(filter, "/api/v1/auth%2Flogin");
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void everyPathMatchingSpringSecuritysRoutingMatcherIsLimitedAndSharesTheBucket() {
        // The security chain permits POST /api/v1/auth/{login,register} through
        // PathPatternRequestMatcher. Every spelling that matcher accepts must be limited
        // by this filter and must canonicalize to the same bucket key.
        org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher loginMatcher =
                org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
                        .pathPattern(org.springframework.http.HttpMethod.POST, "/api/v1/auth/login");
        org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher registerMatcher =
                org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher
                        .pathPattern(org.springframework.http.HttpMethod.POST, "/api/v1/auth/register");

        String[] routedLogins = {
                "/api/v1/auth/login",
                "/api/v1/%61uth/login",
                "/api/v1/auth/%6Cogin",
                "/api/v1/auth/login;jsessionid=abc123",
                "/api/v1/%61uth/%6Cogin;jsessionid=x"
        };
        AuthRateLimitFilter filter = filter(routedLogins.length, 60);
        for (String uri : routedLogins) {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
            request.setRemoteAddr("10.0.0.1");
            assertThat(loginMatcher.matches(request))
                    .as("routing matcher must accept %s", uri)
                    .isTrue();
            assertThat(CanonicalRequestPath.of(request))
                    .as("canonical form of %s", uri)
                    .isEqualTo("/api/v1/auth/login");
            try {
                assertThat(post(filter, uri).getStatus()).isEqualTo(200);
            } catch (Exception ex) {
                throw new AssertionError("filter failed on " + uri, ex);
            }
        }
        // All routed spellings counted in one bucket: the next plain request is blocked.
        try {
            assertThat(post(filter, "/api/v1/auth/login").getStatus()).isEqualTo(429);
        } catch (Exception ex) {
            throw new AssertionError(ex);
        }

        MockHttpServletRequest register = new MockHttpServletRequest("POST", "/api/v1/auth/register");
        register.setRemoteAddr("10.0.0.1");
        assertThat(registerMatcher.matches(register)).isTrue();
    }

    @Test
    void canonicalPathResolvesContextPathAndRejectsUnsafeForms() {
        MockHttpServletRequest withContext = new MockHttpServletRequest("POST", "/app/api/v1/auth/login");
        withContext.setContextPath("/app");
        assertThat(CanonicalRequestPath.of(withContext)).isEqualTo("/api/v1/auth/login");

        assertThat(CanonicalRequestPath.of(request("/api/v1/auth%2Flogin"))).isNull();
        assertThat(CanonicalRequestPath.of(request("/api/v1/auth%5Clogin"))).isNull();
        assertThat(CanonicalRequestPath.of(request("/api/v1/auth%zzlogin"))).isNull();
        assertThat(CanonicalRequestPath.of(request("/../api/v1/auth/login"))).isNull();

        // A literal '+' in a segment is not a space under URI path decoding.
        assertThat(CanonicalRequestPath.of(request("/api/v1/a+b/login"))).isEqualTo("/api/v1/a+b/login");
    }

    private MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setRemoteAddr("127.0.0.1");
        return request;
    }

    private AuthRateLimitFilter filter(int maxAttempts, int windowSeconds) {
        NexaCartProperties properties = new NexaCartProperties();
        properties.getRateLimit().setEnabled(true);
        properties.getRateLimit().setMaxAttempts(maxAttempts);
        properties.getRateLimit().setWindowSeconds(windowSeconds);
        return new AuthRateLimitFilter(properties);
    }

    private MockHttpServletResponse post(AuthRateLimitFilter filter, String uri) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.setRemoteAddr("127.0.0.1");
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }
}
