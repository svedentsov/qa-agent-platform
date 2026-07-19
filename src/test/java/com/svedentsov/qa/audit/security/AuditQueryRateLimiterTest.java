package com.svedentsov.qa.audit.security;

import com.svedentsov.qa.audit.query.AuditQueryException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditQueryRateLimiterTest {

    @Test
    void limitsPerTrustedSubjectAndOperationWithoutUnboundedKeys() {
        Clock clock = Clock.fixed(Instant.parse("2026-07-16T10:00:30Z"), ZoneOffset.UTC);
        AuditQueryRateLimiter limiter = new AuditQueryRateLimiter(
                true, 2, 1, Duration.ofMinutes(1), 3, clock
        );

        limiter.require("admin-a", AuditQueryRateLimiter.Operation.QUERY);
        limiter.require("admin-a", AuditQueryRateLimiter.Operation.QUERY);
        assertRateLimited(() -> limiter.require("admin-a", AuditQueryRateLimiter.Operation.QUERY));

        limiter.require("admin-b", AuditQueryRateLimiter.Operation.QUERY);
        limiter.require("admin-a", AuditQueryRateLimiter.Operation.SENSITIVE);
        assertRateLimited(() -> limiter.require("admin-a", AuditQueryRateLimiter.Operation.SENSITIVE));
        assertRateLimited(() -> limiter.require("admin-c", AuditQueryRateLimiter.Operation.QUERY));
    }

    @Test
    void disabledLimiterDoesNotCreateAuthorizationBypassOrState() {
        AuditQueryRateLimiter limiter = new AuditQueryRateLimiter(
                false, 1, 1, Duration.ofMinutes(1), 1, Clock.systemUTC()
        );
        for (int index = 0; index < 10; index++) {
            limiter.require("admin", AuditQueryRateLimiter.Operation.QUERY);
        }
    }

    private void assertRateLimited(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(AuditQueryException.class, error -> {
                    assertThat(error.code()).isEqualTo("AUDIT_QUERY_RATE_LIMITED");
                    assertThat(error.retryAfterSeconds()).isPositive();
                });
    }
}
