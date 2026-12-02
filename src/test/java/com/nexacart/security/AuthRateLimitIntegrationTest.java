package com.nexacart.security;

import com.nexacart.auth.dto.LoginRequest;
import com.nexacart.auth.service.AuthService;
import com.nexacart.common.exception.ApiException;
import com.nexacart.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import java.net.URI;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = {
        "nexacart.rate-limit.enabled=true", "nexacart.rate-limit.max-attempts=2",
        "nexacart.rate-limit.account-max-attempts=2"
})
class AuthRateLimitIntegrationTest extends IntegrationTestBase {

    @Autowired
    private AuthService authService;

    @Test
    void encodedPathsRouteToLoginAndCannotEscapeTheIpBucket() throws Exception {
        var body = json(Map.of("email", "encoded@example.com", "password", "WrongPassword123!"));
        for (String path : new String[]{"/api/v1/auth/login", "/api/v1/%61uth/%6Cogin"}) {
            mockMvc.perform(post(URI.create(path)).with(request -> {
                request.setRemoteAddr("192.0.2.1");
                return request;
            }).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
        mockMvc.perform(post(URI.create("/api/v1/auth/%6Cogin")).with(request -> {
            request.setRemoteAddr("192.0.2.1");
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
    }

    @Test
    void accountLimitNormalizesEmailAfterBindingAndAppliesAcrossIps() throws Exception {
        for (String email : new String[]{"  ACCOUNT@Example.com  ", "account@example.com"}) {
            assertThatThrownBy(() -> authService.login(new LoginRequest(email, "WrongPassword123!")))
                    .isInstanceOfSatisfying(ApiException.class,
                            error -> assertThat(error.getCode()).isEqualTo("INVALID_CREDENTIALS"));
        }
        mockMvc.perform(post("/api/v1/auth/login").with(request -> {
            request.setRemoteAddr("192.0.2.2");
            return request;
        }).contentType(MediaType.APPLICATION_JSON).content(json(Map.of(
                "email", "ACCOUNT@example.com", "password", "WrongPassword123!"))))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("RATE_LIMIT_EXCEEDED"));
    }
}
