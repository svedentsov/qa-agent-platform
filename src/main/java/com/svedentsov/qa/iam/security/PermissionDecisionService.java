package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.iam.domain.EffectiveAccess;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.domain.IamRoleCodes;
import com.svedentsov.qa.iam.domain.PermissionAudience;
import com.svedentsov.qa.iam.domain.PermissionDefinition;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class PermissionDecisionService {

    private final SecurityContextAccessor securityContextAccessor;
    private final IamIdentityRepository identityRepository;
    private final IamSecurityMetrics metrics;
    private final AuthorizationDeniedCanonicalAuditProducer deniedAudit;
    private final AuditRuntimeSourceReceiptWriter runtimeReceipts;

    @Autowired
    public PermissionDecisionService(
            SecurityContextAccessor securityContextAccessor,
            IamIdentityRepository identityRepository,
            IamSecurityMetrics metrics,
            ObjectProvider<AuthorizationDeniedCanonicalAuditProducer> deniedAudit,
            ObjectProvider<AuditRuntimeSourceReceiptWriter> runtimeReceipts
    ) {
        this.securityContextAccessor = securityContextAccessor;
        this.identityRepository = identityRepository;
        this.metrics = metrics;
        this.deniedAudit = deniedAudit.getIfAvailable(
                AuthorizationDeniedCanonicalAuditProducer::failClosedUnconfigured
        );
        this.runtimeReceipts = runtimeReceipts.getIfAvailable(
                AuditRuntimeSourceReceiptWriter::failClosedUnconfigured
        );
    }

    public PermissionDecisionService(
            SecurityContextAccessor securityContextAccessor,
            IamIdentityRepository identityRepository
    ) {
        this(
                securityContextAccessor,
                identityRepository,
                null,
                singletonProvider(AuthorizationDeniedCanonicalAuditProducer.disabledForIsolatedTests()),
                singletonProvider(AuditRuntimeSourceReceiptWriter.noopForIsolatedTests())
        );
    }

    /** Unit-test/legacy adapter constructor; explain(userId) is unavailable without a repository. */
    public PermissionDecisionService(SecurityContextAccessor securityContextAccessor) {
        this(securityContextAccessor, null);
    }

    public Mono<Boolean> can(String permission) {
        final String required = normalize(permission);
        try {
            IamPermissionCatalog.requireDefinition(required);
        } catch (IamPermissionCatalog.UnknownPermissionException exception) {
            return Mono.just(false);
        }
        return securityContextAccessor.getCurrentTrustedIdentity()
                .map(identity -> isAllowed(identity, required))
                .defaultIfEmpty(false);
    }

    public Mono<Void> require(String permission) {
        String required = normalize(permission);
        return can(required)
                .doOnNext(allowed -> record(required, allowed))
                .flatMap(allowed -> allowed
                ? Mono.empty()
                : deny(required)
                        .then(Mono.error(new AccessDeniedException(
                                "Недостаточно прав: " + required
                        ))));
    }

    public Mono<Void> requireAdminControlPlane(String permission) {
        String required = normalize(permission);
        return ReactiveSecurityContextHolder.getContext()
                .map(context -> context.getAuthentication())
                .filter(this::authenticated)
                .map(Authentication::getPrincipal)
                .filter(IamUserPrincipal.class::isInstance)
                .cast(IamUserPrincipal.class)
                .filter(IamUserPrincipal::isEnabled)
                .filter(principal -> principal.roles().stream()
                        .map(this::normalize)
                        .anyMatch(IamRoleCodes.ROLE_ADMIN::equals))
                .flatMap(principal -> require(required).thenReturn(Boolean.TRUE))
                .switchIfEmpty(Mono.defer(() -> deny(required)
                        .then(Mono.error(new AccessDeniedException(
                                "Требуется роль администратора"
                        )))))
                .then();
    }

    public Mono<EffectiveAccess> explain(UUID userId) {
        if (identityRepository == null) {
            return Mono.error(new IllegalStateException("IAM repository is unavailable"));
        }
        return identityRepository.loadEffectiveAccess(userId);
    }

    /**
     * Persists the same fail-closed canonical denial evidence as a permission
     * check, but identifies the protected resource and policy without claiming
     * that a catalog permission was missing.
     */
    public Mono<Void> recordResourceDenial(
            String policyCode,
            String targetType,
            String targetId
    ) {
        String policy = requireAuditCode(policyCode, "policyCode");
        String resourceType = requireAuditCode(targetType, "targetType");
        String resourceId = requireAuditIdentifier(targetId);
        UUID decisionId = UUID.randomUUID();
        Instant occurredAt = Instant.now();
        return registerDenialReceipt(decisionId, occurredAt)
                .then(deniedAudit.resourceAuthorizationDenied(
                        decisionId,
                        occurredAt,
                        policy,
                        resourceType,
                        resourceId
                ));
    }

    private boolean isAllowed(RequestIdentity identity, String required) {
        PermissionDefinition definition = IamPermissionCatalog.requireDefinition(required);
        boolean authenticatedHuman = identity.trustLevel() == RequestIdentity.TrustLevel.AUTHENTICATED;
        boolean typedService = identity.trustLevel() == RequestIdentity.TrustLevel.SERVER_INTERNAL
                && identity.userId() != null
                && identity.userId().startsWith("service:");
        if ((authenticatedHuman && definition.audience() != PermissionAudience.HUMAN)
                || (typedService && definition.audience() == PermissionAudience.HUMAN)) {
            return false;
        }
        List<String> authorities = identity.authorities();
        if (authorities == null || authorities.isEmpty()) {
            return false;
        }
        Set<String> normalized = authorities.stream()
                .map(this::normalize)
                .collect(java.util.stream.Collectors.toSet());
        if (authenticatedHuman
                && normalized.contains(IamRoleCodes.ROLE_ADMIN)) {
            return true;
        }
        if (normalized.contains(required)) {
            return true;
        }
        LinkedHashSet<String> effective = new LinkedHashSet<>();
        normalized.stream()
                .filter(IamPermissionCatalog.codes()::contains)
                .forEach(code -> effective.addAll(IamPermissionCatalog.expandDependencies(Set.of(code))));
        return effective.contains(required);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private boolean authenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated();
    }

    private void record(String permission, boolean allowed) {
        if (metrics != null) {
            metrics.authorization(permission, allowed);
        }
    }

    private Mono<Void> deny(String requiredPermission) {
        UUID decisionId = UUID.randomUUID();
        Instant occurredAt = Instant.now();
        return registerDenialReceipt(decisionId, occurredAt)
                .then(deniedAudit.authorizationDenied(
                        decisionId,
                        occurredAt,
                        requiredPermission
                ));
    }

    private Mono<Void> registerDenialReceipt(
            UUID decisionId,
            Instant occurredAt
    ) {
        AuditRuntimeSourceReceipt receipt = new AuditRuntimeSourceReceipt(
                "authorization-boundary",
                "authorization.request.denied",
                occurredAt,
                "iam",
                "authorization_decision",
                decisionId.toString(),
                0
        );
        return runtimeReceipts.register(receipt);
    }

    private static String requireAuditCode(String value, String field) {
        String normalized = value == null
                ? ""
                : value.trim().toUpperCase(Locale.ROOT);
        if (!normalized.matches("[A-Z][A-Z0-9_]{0,99}")) {
            throw new IllegalArgumentException(
                    field + " must be an uppercase machine code of 1..100 characters"
            );
        }
        return normalized;
    }

    private static String requireAuditIdentifier(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty() || normalized.length() > 200) {
            throw new IllegalArgumentException(
                    "targetId must contain 1..200 characters"
            );
        }
        return normalized;
    }

    private static <T> ObjectProvider<T> singletonProvider(T value) {
        return new ObjectProvider<>() {
            @Override
            public T getObject(Object... args) {
                return value;
            }

            @Override
            public T getIfAvailable() {
                return value;
            }

            @Override
            public T getObject() {
                return value;
            }
        };
    }
}
