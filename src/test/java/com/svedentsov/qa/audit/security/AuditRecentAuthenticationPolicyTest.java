package com.svedentsov.qa.audit.security;

import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditRecentAuthenticationPolicyTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private final AuditRecentAuthenticationPolicy policy = new AuditRecentAuthenticationPolicy(
            Duration.ofMinutes(5), Clock.fixed(NOW, ZoneOffset.UTC)
    );

    @Test
    void acceptsEnabledIamPrincipalOnlyInsideFreshWindow() {
        StepVerifier.create(policy.require(authentication(NOW.minusSeconds(299))))
                .verifyComplete();

        StepVerifier.create(policy.require(authentication(NOW.minusSeconds(301))))
                .expectErrorSatisfies(error -> assertThat(((AuditQueryException) error).code())
                        .isEqualTo("RECENT_AUTH_REQUIRED"))
                .verify();
    }

    @Test
    void rejectsMissingOrNonIamAuthentication() {
        StepVerifier.create(policy.require(null))
                .expectErrorSatisfies(error -> assertThat(((AuditQueryException) error).code())
                        .isEqualTo("AUTHENTICATION_REQUIRED"))
                .verify();
        StepVerifier.create(policy.require(UsernamePasswordAuthenticationToken.authenticated(
                        "admin", null, List.of())))
                .expectError(AuditQueryException.class)
                .verify();
    }

    private UsernamePasswordAuthenticationToken authentication(Instant authenticatedAt) {
        IamUserPrincipal principal = mock(IamUserPrincipal.class);
        when(principal.isEnabled()).thenReturn(true);
        when(principal.authenticatedAt()).thenReturn(authenticatedAt);
        return UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
    }
}
