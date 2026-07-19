package com.svedentsov.qa.audit.security;

import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditQueryException;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuditScopeAuthorizerTest {

    private static final RequestIdentity ADMIN = RequestIdentity.authenticated(
            "audit-admin", "admin-id", List.of("ROLE_ADMIN"),
            List.of(
                    IamPermissionCatalog.AUDIT_VIEW,
                    IamPermissionCatalog.AUDIT_VIEW_SENSITIVE,
                    IamPermissionCatalog.AUDIT_EXPORT
            ),
            List.of("client-asserted-project-must-not-become-scope"), List.of()
    );

    @Test
    void derivesInstanceScopeOnlyFromTrustedHumanIdentity() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(Mono.empty());
        AuditScopeAuthorizer authorizer = authorizer(permissions);

        StepVerifier.create(withIdentity(ADMIN, authorizer.requireViewScope()))
                .assertNext(scope -> {
                    assertThat(scope.subjectId()).isEqualTo("admin-id");
                    assertThat(scope.mode()).isEqualTo(AuditAuthorizedScope.Mode.INSTANCE_ADMIN);
                    assertThat(scope.authoritySnapshot()).contains(
                            "ROLE_ADMIN", IamPermissionCatalog.AUDIT_VIEW
                    );
                    assertThat(scope.canonical())
                            .doesNotContain("client-asserted-project-must-not-become-scope");
                })
                .verifyComplete();
    }

    @Test
    void sensitiveAndExportScopesRequireBaseViewPermissionFirst() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(Mono.empty());
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW_SENSITIVE))
                .thenReturn(Mono.empty());
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_EXPORT))
                .thenReturn(Mono.empty());
        AuditScopeAuthorizer authorizer = authorizer(permissions);

        StepVerifier.create(withIdentity(ADMIN, authorizer.requireSensitiveScope()))
                .expectNextCount(1)
                .verifyComplete();
        InOrder sensitiveOrder = inOrder(permissions);
        sensitiveOrder.verify(permissions).requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW);
        sensitiveOrder.verify(permissions).requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW_SENSITIVE);

        StepVerifier.create(withIdentity(ADMIN, authorizer.requireExportScope()))
                .expectNextCount(1)
                .verifyComplete();
        verify(permissions).requireAdminControlPlane(IamPermissionCatalog.AUDIT_EXPORT);
    }

    @Test
    void missingBaseViewPermissionFailsClosedBeforeSensitivePermission() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));
        AuditScopeAuthorizer authorizer = authorizer(permissions);

        StepVerifier.create(withIdentity(ADMIN, authorizer.requireSensitiveScope()))
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(AuditQueryException.class,
                                queryError -> assertThat(queryError.code())
                                        .isEqualTo("AUDIT_ACCESS_DENIED")))
                .verify();
        verify(permissions, never())
                .requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW_SENSITIVE);
    }

    @Test
    void clientAssertedOrServerIdentityCannotBecomeHumanAuditViewer() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        AuditScopeAuthorizer authorizer = authorizer(permissions);
        RequestIdentity clientAsserted = new RequestIdentity(
                "spoofed", "spoofed-id", List.of("ROLE_ADMIN"),
                List.of(IamPermissionCatalog.AUDIT_VIEW), List.of(), List.of(),
                RequestIdentity.TrustLevel.CLIENT_ASSERTED
        );
        RequestIdentity serverInternal = new RequestIdentity(
                "service", "service:audit", List.of("ROLE_ADMIN"),
                List.of(IamPermissionCatalog.AUDIT_VIEW), List.of(), List.of(),
                RequestIdentity.TrustLevel.SERVER_INTERNAL
        );

        assertAuthenticationRequired(withIdentity(clientAsserted, authorizer.requireViewScope()));
        assertAuthenticationRequired(withIdentity(serverInternal, authorizer.requireViewScope()));
        verify(permissions, never()).requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW);
    }

    private AuditScopeAuthorizer authorizer(PermissionDecisionService permissions) {
        return new AuditScopeAuthorizer(new SecurityContextAccessor(""), permissions);
    }

    private <T> Mono<T> withIdentity(RequestIdentity identity, Mono<T> operation) {
        return operation.contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }

    private void assertAuthenticationRequired(Mono<?> operation) {
        StepVerifier.create(operation)
                .expectErrorSatisfies(error -> assertThat(error)
                        .isInstanceOfSatisfying(AuditQueryException.class,
                                queryError -> assertThat(queryError.code())
                                        .isEqualTo("AUTHENTICATION_REQUIRED")))
                .verify();
    }
}
