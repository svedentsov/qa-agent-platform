package com.svedentsov.qa.iam.security;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Durable canonical hook for a server-side authorization denial. */
public interface AuthorizationDeniedCanonicalAuditProducer {

    Mono<Void> authorizationDenied(UUID decisionId, Instant occurredAt, String requiredPermission);

    static AuthorizationDeniedCanonicalAuditProducer disabledForIsolatedTests() {
        return (decisionId, occurredAt, permission) -> Mono.empty();
    }

    static AuthorizationDeniedCanonicalAuditProducer failClosedUnconfigured() {
        return (decisionId, occurredAt, permission) -> Mono.error(new IllegalStateException(
                "Canonical authorization denial audit is not configured"
        ));
    }
}
