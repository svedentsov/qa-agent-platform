package com.svedentsov.qa.audit.security;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
public final class AuditScopeAuthorizer {

    private final SecurityContextAccessor securityContext;
    private final PermissionDecisionService permissions;

    public AuditScopeAuthorizer(SecurityContextAccessor securityContext, PermissionDecisionService permissions) {
        this.securityContext = securityContext;
        this.permissions = permissions;
    }

    public Mono<AuditAuthorizedScope> requireViewScope() {
        return requireAdminScope(IamPermissionCatalog.AUDIT_VIEW);
    }

    public Mono<AuditAuthorizedScope> requireSensitiveScope() {
        return requireAdminScope(
                IamPermissionCatalog.AUDIT_VIEW,
                IamPermissionCatalog.AUDIT_VIEW_SENSITIVE
        );
    }

    public Mono<AuditAuthorizedScope> requireExportScope() {
        return requireAdminScope(
                IamPermissionCatalog.AUDIT_VIEW,
                IamPermissionCatalog.AUDIT_EXPORT
        );
    }

    private Mono<AuditAuthorizedScope> requireAdminScope(String... requiredPermissions) {
        return authenticatedHuman()
                .flatMap(identity -> Flux.fromArray(requiredPermissions)
                        .concatMap(permissions::requireAdminControlPlane)
                        .then()
                        .thenReturn(AuditAuthorizedScope.instanceAdmin(identity.userId(), identity.authorities())))
                .onErrorMap(AccessDeniedException.class, ignored -> AuditQueryException.accessDenied());
    }

    public Mono<RequestIdentity> authenticatedHuman() {
        return securityContext.getCurrentTrustedIdentity()
                .filter(identity -> identity.trustLevel() == RequestIdentity.TrustLevel.AUTHENTICATED)
                .switchIfEmpty(Mono.error(AuditQueryException.authenticationRequired()));
    }
}
