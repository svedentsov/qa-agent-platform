package com.svedentsov.qa.shared.security.auth;

import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditOutboxWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.shared.web.RequestIdFilter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Canonical producer for the session authentication boundary. */
@Component
@ConditionalOnProperty(
        name = "app.security.identity.jwt.enabled",
        havingValue = "false",
        matchIfMissing = true
)
public class DefaultAuthCanonicalAuditProducer implements AuthCanonicalAuditProducer {

    private static final String SYSTEM_ACTOR = "authentication-gateway";
    private static final String AUTH_METHOD_PASSWORD = "PASSWORD";

    private final AuditTrustedContextResolver trustedContextResolver;
    private final AuditEventWriter eventWriter;
    private final AuditOutboxWriter outboxWriter;

    public DefaultAuthCanonicalAuditProducer(
            AuditTrustedContextResolver trustedContextResolver,
            AuditEventWriter eventWriter,
            AuditOutboxWriter outboxWriter
    ) {
        this.trustedContextResolver = trustedContextResolver;
        this.eventWriter = eventWriter;
        this.outboxWriter = outboxWriter;
    }

    @Override
    public Mono<Void> loginSucceeded(
            UUID attemptId,
            Instant occurredAt,
            Authentication authentication
    ) {
        return Mono.defer(() -> appendAuthenticated(
                authenticatedDraft(
                        "auth.login.succeeded", "login_attempt", attemptId, occurredAt,
                        AuditOutcome.SUCCESS, null, authentication
                ),
                attemptId,
                authentication,
                "password"
        ));
    }

    @Override
    public Mono<Void> loginFailed(UUID attemptId, Instant occurredAt) {
        return enqueueAnonymous(
                anonymousDraft(
                        "auth.login.failed", "login_attempt", attemptId, occurredAt,
                        AuditOutcome.DENIED, "INVALID_CREDENTIALS",
                        Map.of("authMethod", AUTH_METHOD_PASSWORD, "failureCode", "INVALID_CREDENTIALS")
                ),
                attemptId,
                "password"
        );
    }

    @Override
    public Mono<Void> loginThrottled(UUID attemptId, Instant occurredAt) {
        return enqueueAnonymous(
                anonymousDraft(
                        "auth.login.throttled", "login_attempt", attemptId, occurredAt,
                        AuditOutcome.DENIED, "RATE_LIMITED",
                        Map.of("authMethod", AUTH_METHOD_PASSWORD, "throttleBucket", "LOGIN")
                ),
                attemptId,
                "password"
        );
    }

    @Override
    public Mono<Void> reauthenticationSucceeded(
            UUID attemptId,
            Instant occurredAt,
            Authentication authentication
    ) {
        return Mono.defer(() -> appendAuthenticated(
                authenticatedDraft(
                        "auth.reauthentication.succeeded", "reauthentication_attempt", attemptId,
                        occurredAt, AuditOutcome.SUCCESS, null, authentication
                ),
                attemptId,
                authentication,
                "password"
        ));
    }

    @Override
    public Mono<Void> reauthenticationFailed(UUID attemptId, Instant occurredAt) {
        return enqueueAnonymous(
                anonymousDraft(
                        "auth.login.failed", "reauthentication_attempt", attemptId, occurredAt,
                        AuditOutcome.DENIED, "REAUTHENTICATION_INVALID",
                        Map.of(
                                "authMethod", AUTH_METHOD_PASSWORD,
                                "failureCode", "REAUTHENTICATION_INVALID"
                        )
                ),
                attemptId,
                "password"
        );
    }

    @Override
    public Mono<Void> reauthenticationThrottled(UUID attemptId, Instant occurredAt) {
        return enqueueAnonymous(
                anonymousDraft(
                        "auth.login.throttled", "reauthentication_attempt", attemptId, occurredAt,
                        AuditOutcome.DENIED, "RATE_LIMITED",
                        Map.of(
                                "authMethod", AUTH_METHOD_PASSWORD,
                                "throttleBucket", "REAUTHENTICATION"
                        )
                ),
                attemptId,
                "password"
        );
    }

    @Override
    public Mono<Void> logoutCompleted(
            UUID operationId,
            Instant occurredAt,
            Authentication authentication
    ) {
        return Mono.defer(() -> appendAuthenticated(
                authenticatedDraft(
                        "auth.logout.completed", "logout_request", operationId, occurredAt,
                        AuditOutcome.SUCCESS, null, authentication
                ),
                operationId,
                authentication,
                "session"
        ));
    }

    private Mono<Void> appendAuthenticated(
            AuditEventDraft draft,
            UUID correlationId,
            Authentication authentication,
            String authType
    ) {
        return Mono.deferContextual(context -> eventWriter.append(
                draft,
                authenticatedContext(
                        authentication,
                        authType,
                        correlation(correlationId, context.getOrDefault(
                                RequestIdFilter.REACTOR_CONTEXT_KEY, null
                        ))
                )
        ));
    }

    private Mono<Void> enqueueAnonymous(
            AuditEventDraft draft,
            UUID correlationId,
            String authType
    ) {
        return Mono.deferContextual(context -> {
            TrustedAuditContext trusted = trustedContextResolver.systemContext(
                    SYSTEM_ACTOR,
                    AuditResourceScope.instance(),
                    correlation(correlationId, context.getOrDefault(
                            RequestIdFilter.REACTOR_CONTEXT_KEY, null
                    ))
            );
            return outboxWriter.enqueue(draft, withAuthType(trusted, authType));
        });
    }

    private AuditEventDraft authenticatedDraft(
            String eventType,
            String recordType,
            UUID sourceId,
            Instant occurredAt,
            AuditOutcome outcome,
            String reasonCode,
            Authentication authentication
    ) {
        IamUserPrincipal principal = requireTrustedPrincipal(authentication);
        return new AuditEventDraft(
                eventType, (short) 1, requireOccurredAt(occurredAt), outcome, reasonCode, null,
                new AuditTarget("USER", principal.userId().toString(), null),
                source(recordType, sourceId),
                List.of(),
                Map.of("authMethod", "auth.logout.completed".equals(eventType)
                        ? "SESSION"
                        : AUTH_METHOD_PASSWORD)
        );
    }

    private AuditEventDraft anonymousDraft(
            String eventType,
            String recordType,
            UUID sourceId,
            Instant occurredAt,
            AuditOutcome outcome,
            String reasonCode,
            Map<String, Object> metadata
    ) {
        return new AuditEventDraft(
                eventType, (short) 1, requireOccurredAt(occurredAt), outcome, reasonCode, null,
                new AuditTarget("AUTHENTICATION_ATTEMPT", requireId(sourceId).toString(), null),
                source(recordType, sourceId),
                List.of(),
                metadata
        );
    }

    private AuditSource source(String recordType, UUID sourceId) {
        return new AuditSource(
                "auth", recordType, requireId(sourceId).toString(), 0, AuditProvenance.NATIVE
        );
    }

    private TrustedAuditContext authenticatedContext(
            Authentication authentication,
            String authType,
            AuditCorrelation correlation
    ) {
        IamUserPrincipal principal = requireTrustedPrincipal(authentication);
        AuditPrincipal actor = new AuditPrincipal(
                AuditActorType.HUMAN, principal.userId().toString(), null
        );
        return new TrustedAuditContext(
                actor,
                actor,
                null,
                null,
                authType,
                null,
                null,
                null,
                AuditResourceScope.instance(),
                correlation
        );
    }

    private TrustedAuditContext withAuthType(TrustedAuditContext context, String authType) {
        return new TrustedAuditContext(
                context.actor(), context.initiator(), context.parentActor(), context.impersonatorUserId(),
                authType, context.tokenFingerprint(), null, null, context.scope(), context.correlation()
        );
    }

    private AuditCorrelation correlation(UUID operationId, String requestId) {
        return new AuditCorrelation(
                requestId,
                requireId(operationId).toString(),
                null, null, null, null,
                null, null, null, null, null, null, null, null, null
        );
    }

    private IamUserPrincipal requireTrustedPrincipal(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || !(authentication.getPrincipal() instanceof IamUserPrincipal principal)
                || principal.userId() == null
                || principal.accountType() != IamAccountType.HUMAN) {
            throw new IllegalStateException(
                    "A successful authentication Audit event requires a trusted HUMAN IAM principal"
            );
        }
        return principal;
    }

    private UUID requireId(UUID value) {
        if (value == null) {
            throw new IllegalArgumentException("A stable authentication Audit source id is required");
        }
        return value;
    }

    private Instant requireOccurredAt(Instant value) {
        if (value == null) {
            throw new IllegalArgumentException("Authentication Audit occurrence time is required");
        }
        return value;
    }
}
