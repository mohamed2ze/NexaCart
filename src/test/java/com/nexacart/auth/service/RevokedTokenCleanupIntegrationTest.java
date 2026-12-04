package com.nexacart.auth.service;

import com.nexacart.auth.repository.RevokedTokenRepository;
import com.nexacart.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RevokedTokenCleanupIntegrationTest extends IntegrationTestBase {

    @Autowired
    private RevokedTokenCleanupJob cleanupJob;

    @Autowired
    private RevokedTokenRepository revokedTokens;

    @Test
    @Transactional
    void retainsRevocationsThroughTheClockSkewBoundary() throws Exception {
        UUID user = userId(registerCustomer("cleanup@example.com"));
        Instant now = Instant.parse("2031-03-01T12:00:00Z");
        Instant cutoff = now.minusSeconds(60);
        revokedTokens.insertIfAbsent(UUID.randomUUID(), "before-cutoff", user, cutoff.minusMillis(1), cutoff);
        revokedTokens.insertIfAbsent(UUID.randomUUID(), "at-cutoff", user, cutoff, cutoff);
        revokedTokens.insertIfAbsent(UUID.randomUUID(), "after-cutoff", user, cutoff.plusMillis(1), cutoff);

        cleanupJob.removeExpiredTokens(now);

        assertThat(revokedTokens.existsByJti("before-cutoff")).isFalse();
        assertThat(revokedTokens.existsByJti("at-cutoff")).isTrue();
        assertThat(revokedTokens.existsByJti("after-cutoff")).isTrue();
    }
}
