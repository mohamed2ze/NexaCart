package com.nexacart.security;

import com.nexacart.auth.repository.RevokedTokenRepository;
import com.nexacart.common.exception.ApiException;
import com.nexacart.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class JwtSubjectsTest {

    @Test
    void missingAndMalformedSubjectsFailClosedWithoutDatabaseLookups() {
        var tokens = mock(RevokedTokenRepository.class);
        var users = mock(UserRepository.class);
        var validator = new JwtTokenValidator(tokens, users);
        var missing = Jwt.withTokenValue("test-value").header("alg", "HS256").claim("jti", "jti").build();
        var malformed = Jwt.withTokenValue("test-value").header("alg", "HS256")
                .claim("jti", "jti").subject("not-a-uuid").build();
        for (var token : new Jwt[]{missing, malformed}) {
            assertThat(validator.validate(token).hasErrors()).isTrue();
            assertThatThrownBy(() -> JwtSubjects.userId(token)).isInstanceOfSatisfying(ApiException.class,
                    error -> assertThat(error.getCode()).isEqualTo("INVALID_TOKEN"));
        }
        verifyNoInteractions(users);
        UUID subject = UUID.randomUUID();
        assertThat(JwtSubjects.userId(Jwt.withTokenValue("test-value")
                .header("alg", "HS256").subject(subject.toString()).build())).isEqualTo(subject);
    }
}
