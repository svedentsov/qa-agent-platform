package com.svedentsov.qa.audit.security;

import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public final class AuditRecentAuthenticationPolicy {

    private final Duration window;
    private final Clock clock;

    @Autowired
    public AuditRecentAuthenticationPolicy(IamSecurityProperties properties) {
        this(properties.getRecentAuthenticationWindow(), Clock.systemUTC());
    }

    public AuditRecentAuthenticationPolicy(Duration window, Clock clock) {
        if (window == null || window.isZero() || window.isNegative()) {
            throw new IllegalArgumentException("Recent authentication window must be positive");
        }
        this.window = window;
        this.clock = clock;
    }

    public Mono<Void> require(Authentication authentication) {
        return Mono.fromRunnable(() -> {
            if (authentication == null || !authentication.isAuthenticated()
                    || !(authentication.getPrincipal() instanceof IamUserPrincipal principal)
                    || !principal.isEnabled()) {
                throw AuditQueryException.authenticationRequired();
            }
            Instant authenticatedAt = principal.authenticatedAt();
            if (authenticatedAt == null
                    || authenticatedAt.isBefore(clock.instant().minus(window))) {
                throw AuditQueryException.recentAuthenticationRequired();
            }
        });
    }
}
