package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Component
public class DefaultAuthorizationDeniedCanonicalAuditProducer
        implements AuthorizationDeniedCanonicalAuditProducer {

    private final AuditOutboxWriter outboxWriter;
    private final AuditTrustedContextResolver contextResolver;

    public DefaultAuthorizationDeniedCanonicalAuditProducer(
            AuditOutboxWriter outboxWriter,
            AuditTrustedContextResolver contextResolver
    ) {
        this.outboxWriter = outboxWriter;
        this.contextResolver = contextResolver;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Mono<Void> authorizationDenied(
            UUID decisionId,
            Instant occurredAt,
            String requiredPermission
    ) {
        return Mono.defer(() -> {
            String permission = normalizePermission(requiredPermission);
            String stableDecisionId = requireDecisionId(decisionId).toString();
            AuditCorrelation correlation = new AuditCorrelation(
                    null, stableDecisionId, null, null, null, null,
                    null, null, null, null, null, null, null, null, null
            );
            AuditEventDraft draft = new AuditEventDraft(
                    "authorization.request.denied",
                    (short) 1,
                    requireOccurredAt(occurredAt),
                    AuditOutcome.DENIED,
                    "PERMISSION_REQUIRED",
                    null,
                    new AuditTarget("PERMISSION", permission, null),
                    new AuditSource(
                            "iam", "authorization_decision", stableDecisionId, 0,
                            AuditProvenance.NATIVE
                    ),
                    List.of(),
                    Map.of(
                            "permissionCodes", List.of(permission),
                            "authorizationDecisionId", stableDecisionId,
                            "policyCode", "SERVER_PERMISSION_CHECK"
                    )
            );
            Mono<TrustedAuditContext> context = contextResolver.currentIdentity(
                            AuditResourceScope.instance(), correlation, null, null
                    )
                    .onErrorResume(IllegalStateException.class, ignored -> Mono.just(
                            contextResolver.systemContext(
                                    "authorization-gateway",
                                    AuditResourceScope.instance(),
                                    correlation
                            )
                    ));
            return context.flatMap(trusted -> outboxWriter.enqueue(draft, trusted));
        });
    }

    private String normalizePermission(String value) {
        String normalized = value == null ? "UNKNOWN" : value.trim().toUpperCase(Locale.ROOT);
        if (normalized.matches("[A-Z][A-Z0-9_]{0,99}")) {
            return normalized;
        }
        return "UNKNOWN";
    }

    private UUID requireDecisionId(UUID value) {
        if (value == null) {
            throw new IllegalArgumentException("A stable authorization decision id is required");
        }
        return value;
    }

    private Instant requireOccurredAt(Instant value) {
        if (value == null) {
            throw new IllegalArgumentException("Authorization decision occurrence time is required");
        }
        return value;
    }
}
