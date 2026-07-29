package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceipt;
import com.svedentsov.qa.shared.audit.spi.AuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PermissionDecisionServiceTest {

    private final PermissionDecisionService service =
            new PermissionDecisionService(new SecurityContextAccessor(""));

    @Test
    void adminControlPlaneRequiresBothTrustedAdminRoleAndLogicalPermission() {
        StepVerifier.create(withHumanPrincipal(
                        service.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_VIEW),
                        "ROLE_USER",
                        RequestIdentity.authenticated(
                                "ordinary", "user-id", List.of("ROLE_USER"),
                                List.of(IamPermissionCatalog.IAM_USERS_VIEW), List.of(), List.of()
                        )))
                .expectError(AccessDeniedException.class)
                .verify();

        StepVerifier.create(withHumanPrincipal(
                        service.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_MANAGE),
                        "ROLE_ADMIN",
                        RequestIdentity.authenticated(
                                "admin", "admin-id", List.of("ROLE_ADMIN"), List.of(), List.of(), List.of()
                        )
                ))
                .verifyComplete();
    }

    @Test
    void servicePrincipalCannotEnterBrowserIamEvenWithAdminAuthorities() {
        UsernamePasswordAuthenticationToken serviceAuthentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        "scheduler-service", null, List.of());
        RequestIdentity serviceIdentity = new RequestIdentity(
                "scheduler-service", "service:scheduler", List.of("ROLE_ADMIN"),
                List.of(IamPermissionCatalog.IAM_USERS_VIEW)
        );

        StepVerifier.create(service.requireAdminControlPlane(IamPermissionCatalog.IAM_USERS_VIEW)
                        .contextWrite(ReactiveSecurityContextHolder.withAuthentication(serviceAuthentication))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, serviceIdentity)))
                .expectError(AccessDeniedException.class)
                .verify();

        StepVerifier.create(service.can(IamPermissionCatalog.IAM_USERS_VIEW)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, serviceIdentity)))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    void authenticatedHumanCannotUseServiceAudienceEvenWithInjectedAuthority() {
        RequestIdentity human = RequestIdentity.authenticated(
                "human", "human-id", List.of(),
                List.of(IamPermissionCatalog.ORCHESTRATION_WORKER), List.of(), List.of()
        );

        StepVerifier.create(service.can(IamPermissionCatalog.ORCHESTRATION_WORKER)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, human)))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    void unknownPermissionFailsClosed() {
        StepVerifier.create(service.can("IAM_NOT_IN_CATALOG")
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                new RequestIdentity("admin-id", "admin", List.of("ROLE_ADMIN"), List.of())
                        )))
                .expectNext(false)
                .verifyComplete();
    }

    @Test
    void deniedDecisionReceiptUsesExactlyTheCanonicalSourceCoordinates() {
        SecurityContextAccessor security = new SecurityContextAccessor("");
        AtomicReference<AuditRuntimeSourceReceipt> receipt = new AtomicReference<>();
        AtomicReference<DeniedCall> canonical = new AtomicReference<>();
        AuditRuntimeSourceReceiptWriter receiptWriter = value ->
                reactor.core.publisher.Mono.fromRunnable(() -> receipt.set(value));
        AuthorizationDeniedCanonicalAuditProducer denied = (id, occurredAt, permission) ->
                reactor.core.publisher.Mono.fromRunnable(() -> canonical.set(
                        new DeniedCall(id, occurredAt, permission)
                ));
        PermissionDecisionService target = new PermissionDecisionService(
                security,
                null,
                null,
                provider(denied),
                provider(receiptWriter)
        );
        RequestIdentity identity = RequestIdentity.authenticated(
                "ordinary", "user-id", List.of("ROLE_USER"), List.of(), List.of(), List.of()
        );

        StepVerifier.create(target.require(IamPermissionCatalog.IAM_USERS_MANAGE)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                .expectError(AccessDeniedException.class)
                .verify();

        assertThat(receipt.get()).isNotNull();
        assertThat(canonical.get()).isNotNull();
        assertThat(receipt.get().producerId()).isEqualTo("authorization-boundary");
        assertThat(receipt.get().expectedEventType()).isEqualTo("authorization.request.denied");
        assertThat(receipt.get().sourceSystem()).isEqualTo("iam");
        assertThat(receipt.get().sourceRecordType()).isEqualTo("authorization_decision");
        assertThat(receipt.get().sourceRecordId()).isEqualTo(canonical.get().id().toString());
        assertThat(receipt.get().occurredAt()).isEqualTo(canonical.get().occurredAt());
        assertThat(canonical.get().permission()).isEqualTo(IamPermissionCatalog.IAM_USERS_MANAGE);
    }

    @Test
    void resourceDenialUsesCanonicalReceiptAndResourceCoordinates() {
        SecurityContextAccessor security = new SecurityContextAccessor("");
        AtomicReference<AuditRuntimeSourceReceipt> receipt = new AtomicReference<>();
        AtomicReference<ResourceDeniedCall> canonical = new AtomicReference<>();
        AuditRuntimeSourceReceiptWriter receiptWriter = value ->
                reactor.core.publisher.Mono.fromRunnable(() -> receipt.set(value));
        AuthorizationDeniedCanonicalAuditProducer denied =
                new AuthorizationDeniedCanonicalAuditProducer() {
                    @Override
                    public reactor.core.publisher.Mono<Void> authorizationDenied(
                            UUID id,
                            Instant occurredAt,
                            String permission
                    ) {
                        return reactor.core.publisher.Mono.error(
                                new AssertionError("Permission denial was not expected")
                        );
                    }

                    @Override
                    public reactor.core.publisher.Mono<Void> resourceAuthorizationDenied(
                            UUID id,
                            Instant occurredAt,
                            String policyCode,
                            String targetType,
                            String targetId
                    ) {
                        return reactor.core.publisher.Mono.fromRunnable(() ->
                                canonical.set(new ResourceDeniedCall(
                                        id,
                                        occurredAt,
                                        policyCode,
                                        targetType,
                                        targetId
                                )));
                    }
                };
        PermissionDecisionService target = new PermissionDecisionService(
                security,
                null,
                null,
                provider(denied),
                provider(receiptWriter)
        );

        StepVerifier.create(target.recordResourceDenial(
                        "push_quality_project_scope",
                        "project",
                        "7d193b11-3063-48b4-9abc-1df88c866eb1"
                ))
                .verifyComplete();

        assertThat(receipt.get()).isNotNull();
        assertThat(canonical.get()).isNotNull();
        assertThat(receipt.get().producerId()).isEqualTo("authorization-boundary");
        assertThat(receipt.get().expectedEventType())
                .isEqualTo("authorization.request.denied");
        assertThat(receipt.get().sourceSystem()).isEqualTo("iam");
        assertThat(receipt.get().sourceRecordType())
                .isEqualTo("authorization_decision");
        assertThat(receipt.get().sourceRecordId())
                .isEqualTo(canonical.get().id().toString());
        assertThat(receipt.get().occurredAt())
                .isEqualTo(canonical.get().occurredAt());
        assertThat(canonical.get().policyCode())
                .isEqualTo("PUSH_QUALITY_PROJECT_SCOPE");
        assertThat(canonical.get().targetType()).isEqualTo("PROJECT");
        assertThat(canonical.get().targetId())
                .isEqualTo("7d193b11-3063-48b4-9abc-1df88c866eb1");
    }

    private <T> reactor.core.publisher.Mono<T> withHumanPrincipal(
            reactor.core.publisher.Mono<T> operation,
            String role,
            RequestIdentity identity
    ) {
        IamUserPrincipal principal = mock(IamUserPrincipal.class);
        when(principal.isEnabled()).thenReturn(true);
        when(principal.roles()).thenReturn(List.of(role));
        UsernamePasswordAuthenticationToken authentication =
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
        return operation
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication))
                .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity));
    }

    private static <T> ObjectProvider<T> provider(T value) {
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

    private record DeniedCall(UUID id, Instant occurredAt, String permission) {
    }

    private record ResourceDeniedCall(
            UUID id,
            Instant occurredAt,
            String policyCode,
            String targetType,
            String targetId
    ) {
    }
}
