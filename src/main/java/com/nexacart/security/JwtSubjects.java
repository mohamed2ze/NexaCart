package com.nexacart.security;

import com.nexacart.common.exception.ApiException;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.UUID;

/** HTTP principal extraction; business ownership checks still belong in services. */
public final class JwtSubjects {

    private JwtSubjects() {
    }

    public static UUID userId(Jwt jwt) {
        String subject = jwt.getSubject();
        if (subject != null) {
            try {
                return UUID.fromString(subject);
            } catch (IllegalArgumentException ex) {
                throw ApiException.unauthorized("INVALID_TOKEN", "Token subject is invalid");
            }
        }
        throw ApiException.unauthorized("INVALID_TOKEN", "Token subject is missing");
    }
}
