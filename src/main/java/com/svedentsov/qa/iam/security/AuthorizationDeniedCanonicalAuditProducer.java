package com.svedentsov.qa.iam.security;

import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.UUID;

/** Durable canonical hook for a server-side authorization denial. */
public interface AuthorizationDeniedCanonicalAuditProducer {

    Mono<Void> authorizationDenied(UUID decisionId, Instant occurredAt, String requiredPermission);

    /**
     * Records a denial caused by an authenticated actor crossing a server-owned
     * resource boundary. The default keeps isolated lambda adapters source
     * compatible; the production producer overrides it with resource-specific
     * target coordinates instead of inventing a permission code.
     */
    default Mono<Void> resourceAuthorizationDenied(
            UUID decisionId,
            Instant occurredAt,
            String policyCode,
            String targetType,
            String targetId
    ) {
        return authorizationDenied(decisionId, occurredAt, policyCode);
    }

    static AuthorizationDeniedCanonicalAuditProducer disabledForIsolatedTests() {
        return (decisionId, occurredAt, permission) -> Mono.empty();
    }

    static AuthorizationDeniedCanonicalAuditProducer failClosedUnconfigured() {
        return (decisionId, occurredAt, permission) -> Mono.error(new IllegalStateException(
                "Canonical authorization denial audit is not configured"
        ));
    }
}
