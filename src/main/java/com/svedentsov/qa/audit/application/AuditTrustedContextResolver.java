package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.web.RequestIdFilter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.EnumSet;
import java.util.Locale;

/** Resolves human/service Audit identity only from the trusted Reactor security context. */
@Component
public class AuditTrustedContextResolver {

    private static final EnumSet<AuditActorType> ALLOWED_AGENT_INITIATORS = EnumSet.of(
            AuditActorType.HUMAN,
            AuditActorType.SERVICE,
            AuditActorType.SYSTEM,
            AuditActorType.INTEGRATION,
            AuditActorType.API_KEY,
            AuditActorType.RECOVERY
    );

    private final SecurityContextAccessor securityContextAccessor;

    public AuditTrustedContextResolver(SecurityContextAccessor securityContextAccessor) {
        this.securityContextAccessor = securityContextAccessor;
    }

    public Mono<TrustedAuditContext> currentIdentity(
            AuditActorType actorType,
            AuditResourceScope authoritativeScope,
            AuditCorrelation authoritativeCorrelation,
            String serverResolvedRemoteAddress,
            String serverResolvedUserAgent
    ) {
        if (actorType != AuditActorType.HUMAN && actorType != AuditActorType.SERVICE) {
            return Mono.error(new IllegalArgumentException(
                    "Current request identity can only resolve HUMAN or SERVICE Audit actors"
            ));
        }
        return Mono.deferContextual(reactorContext -> securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new IllegalStateException("Trusted request identity is required")))
                .map(identity -> context(
                        identity,
                        actorType,
                        authoritativeScope,
                        withRequestId(authoritativeCorrelation, reactorContext.getOrDefault(
                                RequestIdFilter.REACTOR_CONTEXT_KEY, null
                        )),
                        serverResolvedRemoteAddress,
                        serverResolvedUserAgent
                )));
    }

    /**
     * Resolves the actor kind from the server-owned trust level. Interactive
     * authenticated sessions are HUMAN; fixed/internal identities are SERVICE.
     */
    public Mono<TrustedAuditContext> currentIdentity(
            AuditResourceScope authoritativeScope,
            AuditCorrelation authoritativeCorrelation,
            String serverResolvedRemoteAddress,
            String serverResolvedUserAgent
    ) {
        return Mono.deferContextual(reactorContext -> securityContextAccessor.getCurrentTrustedIdentity()
                .switchIfEmpty(Mono.error(new IllegalStateException("Trusted request identity is required")))
                .map(identity -> context(
                        identity,
                        identity.trustLevel() == RequestIdentity.TrustLevel.AUTHENTICATED
                                ? AuditActorType.HUMAN
                                : AuditActorType.SERVICE,
                        authoritativeScope,
                        withRequestId(authoritativeCorrelation, reactorContext.getOrDefault(
                                RequestIdFilter.REACTOR_CONTEXT_KEY, null
                        )),
                        serverResolvedRemoteAddress,
                        serverResolvedUserAgent
                )));
    }

    /** Builds a server-owned effective-agent responsibility chain. */
    public TrustedAuditContext agentContext(
            AuditPrincipal effectiveAgent,
            AuditPrincipal trustedInitiator,
            AuditPrincipal parentAgent,
            AuditResourceScope authoritativeScope,
            AuditCorrelation authoritativeCorrelation
    ) {
        if (effectiveAgent == null || effectiveAgent.type() != AuditActorType.AGENT) {
            throw new IllegalArgumentException("Effective agent must use AGENT actor type");
        }
        if (trustedInitiator == null || !ALLOWED_AGENT_INITIATORS.contains(trustedInitiator.type())) {
            throw new IllegalArgumentException("Agent execution requires a non-agent trusted initiator");
        }
        if (parentAgent != null && parentAgent.type() != AuditActorType.AGENT) {
            throw new IllegalArgumentException("Parent actor must use AGENT actor type");
        }
        return new TrustedAuditContext(
                effectiveAgent,
                trustedInitiator,
                parentAgent,
                null,
                null,
                null,
                null,
                null,
                requireScope(authoritativeScope),
                authoritativeCorrelation == null ? AuditCorrelation.empty() : authoritativeCorrelation
        );
    }

    /** Builds a scheduler/platform context without inventing a HUMAN actor. */
    public TrustedAuditContext systemContext(
            String stableSystemId,
            AuditResourceScope authoritativeScope,
            AuditCorrelation authoritativeCorrelation
    ) {
        if (stableSystemId == null || stableSystemId.isBlank()) {
            throw new IllegalArgumentException("A stable system actor id is required");
        }
        return new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.SYSTEM, stableSystemId.trim(), null),
                null, null, null, null, null, null, null,
                requireScope(authoritativeScope),
                authoritativeCorrelation == null ? AuditCorrelation.empty() : authoritativeCorrelation
        );
    }

    public TrustedAuditContext recoveryContext(
            String stableOperatorId,
            AuditResourceScope authoritativeScope,
            AuditCorrelation authoritativeCorrelation
    ) {
        if (stableOperatorId == null
                || !stableOperatorId.matches("[A-Za-z0-9][A-Za-z0-9_.:@-]{0,199}")) {
            throw new IllegalArgumentException("A normalized stable recovery operator id is required");
        }
        return new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.RECOVERY, stableOperatorId, null),
                null, null, null, "recovery", null, null, null,
                requireScope(authoritativeScope),
                authoritativeCorrelation == null ? AuditCorrelation.empty() : authoritativeCorrelation
        );
    }

    private TrustedAuditContext context(
            RequestIdentity identity,
            AuditActorType actorType,
            AuditResourceScope scope,
            AuditCorrelation correlation,
            String remoteAddress,
            String userAgent
    ) {
        if (!identity.trustedForWorkflow() || identity.userId() == null || identity.userId().isBlank()) {
            throw new IllegalStateException("Trusted request identity with a stable subject is required");
        }
        AuditPrincipal actor = new AuditPrincipal(actorType, identity.userId(), identity.username());
        return new TrustedAuditContext(
                actor,
                actorType == AuditActorType.HUMAN ? actor : null,
                null,
                null,
                identity.trustLevel().name().toLowerCase(Locale.ROOT),
                null,
                remoteAddress,
                userAgent,
                requireScope(scope),
                correlation == null ? AuditCorrelation.empty() : correlation
        );
    }

    private AuditCorrelation withRequestId(AuditCorrelation correlation, String requestId) {
        AuditCorrelation safeCorrelation = correlation == null ? AuditCorrelation.empty() : correlation;
        return requestId == null ? safeCorrelation : safeCorrelation.withRequestId(requestId);
    }

    private AuditResourceScope requireScope(AuditResourceScope scope) {
        if (scope == null || scope.type() == null) {
            throw new IllegalArgumentException("Authoritative Audit scope is required");
        }
        return scope;
    }
}
