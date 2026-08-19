package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.EffectiveAccess;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.domain.IamUserRecord;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BackgroundAuthorizationServiceTest {

    private final UUID userId = UUID.randomUUID();
    private final Instant now = Instant.parse("2026-07-16T00:00:00Z");
    private final IamIdentityRepository repository = mock(IamIdentityRepository.class);
    private final IamSecurityProperties properties = new IamSecurityProperties();
    private final IamSecurityMetrics metrics = mock(IamSecurityMetrics.class);
    private final LocalAuthorizationRevocationBus revocations = new LocalAuthorizationRevocationBus();
    private final BackgroundAuthorizationService service = new BackgroundAuthorizationService(
            repository, properties, metrics, Clock.fixed(now, ZoneOffset.UTC), revocations);
    private IamUserRecord activeUser;

    @BeforeEach
    void setUp() {
        activeUser = user(IamUserStatus.ACTIVE);
        when(repository.findById(userId)).thenReturn(Mono.just(activeUser));
        when(repository.findActiveProjectIds(userId)).thenReturn(Flux.empty());
    }

    @Test
    void revokedBetweenPrepareAndExecuteNeverInvokesSideEffectSupplier() {
        BackgroundAuthorizationSnapshot queued = snapshot("stamp-before-revoke");
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("stamp-after-revoke")));
        AtomicBoolean invoked = new AtomicBoolean();

        StepVerifier.create(service.authorizeSideEffect(queued, () -> {
                    invoked.set(true);
                    return Mono.just("must-not-run");
                }))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();

        assertThat(invoked).isFalse();
    }

    @Test
    void currentActorPermissionAndOwnerScopeAllowDeferredSideEffect() {
        BackgroundAuthorizationSnapshot queued = new BackgroundAuthorizationSnapshot(
                userId,
                "current-stamp",
                IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                AuthorizationResourceScope.owner(userId.toString()),
                now
        );
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("current-stamp")));
        AtomicBoolean invoked = new AtomicBoolean();

        StepVerifier.create(service.authorizeSideEffect(queued, () -> {
                    invoked.set(true);
                    return Mono.just("executed");
                }))
                .expectNext("executed")
                .verifyComplete();

        assertThat(invoked).isTrue();
    }

    @Test
    void authorizedSideEffectReceivesServerReconstructedHumanIdentity() {
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("current-stamp")));

        Mono<RequestIdentity> sideEffect = Mono.deferContextual(context -> {
            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
            return Mono.just(identity);
        });

        StepVerifier.create(service.authorizeSideEffect(snapshot("current-stamp"), () -> sideEffect))
                .assertNext(identity -> {
                    assertThat(identity.trustLevel()).isEqualTo(RequestIdentity.TrustLevel.AUTHENTICATED);
                    assertThat(identity.userId()).isEqualTo(userId.toString());
                    assertThat(identity.username()).isEqualTo("admin");
                    assertThat(identity.permissions())
                            .containsExactly(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE);
                })
                .verifyComplete();
    }

    @Test
    void authorizedStreamingSideEffectReceivesServerReconstructedHumanIdentity() {
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("current-stamp")));

        StepVerifier.create(service.authorizeStreamingSideEffect(
                        snapshot("current-stamp"),
                        () -> Flux.deferContextual(context -> {
                            RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
                            return Flux.just(identity.userId());
                        })))
                .expectNext(userId.toString())
                .verifyComplete();
    }

    @Test
    void projectSnapshotUsesFreshDatabaseMembershipAndTenantFailsClosed() {
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("current-stamp")));
        UUID projectId = UUID.randomUUID();
        when(repository.findActiveProjectIds(userId)).thenReturn(Flux.just(projectId));
        when(repository.hasProjectAccess(userId, "admin", false, projectId))
                .thenReturn(Mono.just(true), Mono.just(false));

        StepVerifier.create(service.revalidate(new BackgroundAuthorizationSnapshot(
                        userId, "current-stamp", IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                        AuthorizationResourceScope.project(projectId.toString()), now)))
                .verifyComplete();

        StepVerifier.create(service.revalidate(new BackgroundAuthorizationSnapshot(
                        userId, "current-stamp", IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                        AuthorizationResourceScope.project(projectId.toString()), now)))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();

        StepVerifier.create(service.revalidate(new BackgroundAuthorizationSnapshot(
                        userId, "current-stamp", IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                        AuthorizationResourceScope.tenant("tenant-outside-membership"), now)))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
    }

    @Test
    void reconstructedHumanIdentityCarriesFreshDurableProjectIds() {
        UUID projectId = UUID.randomUUID();
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("current-stamp")));
        when(repository.findActiveProjectIds(userId)).thenReturn(Flux.just(projectId));

        StepVerifier.create(service.authorizeSideEffect(
                        snapshot("current-stamp"),
                        () -> Mono.deferContextual(context -> Mono.just(
                                context.<RequestIdentity>get(RequestIdentity.CONTEXT_KEY)
                                        .projectIds()))))
                .expectNext(List.of(projectId.toString()))
                .verifyComplete();
    }

    @Test
    void captureUsesAuthenticatedIamPrincipalAndDatabaseCurrentDecision() {
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("current-stamp")));
        IamUserPrincipal principal = principal("current-stamp");
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(
                principal, "", principal.getAuthorities());

        StepVerifier.create(service.capture(
                        IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                        AuthorizationResourceScope.instance("model:qwen")
                ).contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication)))
                .assertNext(snapshot -> {
                    assertThat(snapshot.actorUserId()).isEqualTo(userId);
                    assertThat(snapshot.authorizationStamp()).isEqualTo("current-stamp");
                    assertThat(snapshot.resourceScope().identifier()).isEqualTo("model:qwen");
                    assertThat(snapshot.capturedAt()).isEqualTo(now);
                })
                .verifyComplete();
    }

    @Test
    void externalJwtLeaseUsesClaimsAndExpiryWithoutCreatingLocalIamIdentity() {
        Jwt jwt = Jwt.withTokenValue("external-token")
                .header("alg", "none")
                .subject("external-user-42")
                .issuedAt(now.minusSeconds(30))
                .expiresAt(now.plusSeconds(120))
                .claim("preferred_username", "external.admin")
                .claim("permissions", List.of(IamPermissionCatalog.AGENTOPS_MODEL_EDIT))
                .build();
        JwtAuthenticationToken authentication = new JwtAuthenticationToken(
                jwt,
                List.of(new SimpleGrantedAuthority("SCOPE_platform")));

        StepVerifier.create(service.captureLease(
                                IamPermissionCatalog.AGENTOPS_MODEL_EDIT,
                                AuthorizationResourceScope.instance("agentops-generation"))
                        .flatMap(lease -> service.authorizeSideEffect(
                                lease,
                                () -> Mono.deferContextual(context -> {
                                    RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
                                    BackgroundAuthorizationLease inherited = context.get(
                                            BackgroundAuthorizationLease.class);
                                    return Mono.just(List.of(
                                            identity.userId(),
                                            identity.username(),
                                            Boolean.toString(inherited.local())
                                    ));
                                })))
                        .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication)))
                .expectNext(List.of("external-user-42", "external.admin", "false"))
                .verifyComplete();

        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).findById(any());
    }

    @Test
    void serverFixedIdentityTakesPrecedenceAndCarriesTenantAndProjectScopesIntoLease() {
        RequestIdentity fixed = RequestIdentity.serverFixed(
                "e2e-owner",
                "fixed-user-42",
                List.of("ADMIN"),
                List.of(IamPermissionCatalog.PLATFORM_USE),
                List.of("project-a"),
                List.of("tenant-a")
        );

        StepVerifier.create(service.captureLease(
                                IamPermissionCatalog.PLATFORM_USE,
                                AuthorizationResourceScope.instance("assistant-turn"))
                        .flatMap(lease -> service.authorizeSideEffect(
                                lease,
                                () -> Mono.deferContextual(context -> {
                                    RequestIdentity identity = context.get(RequestIdentity.CONTEXT_KEY);
                                    return Mono.just(List.of(
                                            identity.userId(),
                                            identity.projectIds().getFirst(),
                                            identity.tenantIds().getFirst(),
                                            Boolean.toString(lease.local())
                                    ));
                                })))
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, fixed)))
                .expectNext(List.of("fixed-user-42", "project-a", "tenant-a", "false"))
                .verifyComplete();

        org.mockito.Mockito.verify(repository, org.mockito.Mockito.never()).findById(any());
    }

    @Test
    void externalJwtWithoutRequiredPermissionFailsClosed() {
        Jwt jwt = Jwt.withTokenValue("external-token")
                .header("alg", "none")
                .subject("external-user-42")
                .issuedAt(now.minusSeconds(30))
                .expiresAt(now.plusSeconds(120))
                .claim("permissions", List.of(IamPermissionCatalog.AGENTOPS_VIEW))
                .build();

        StepVerifier.create(service.captureLease(
                                IamPermissionCatalog.AGENTOPS_MODEL_EDIT,
                                AuthorizationResourceScope.instance("agentops-generation"))
                        .contextWrite(ReactiveSecurityContextHolder.withAuthentication(
                                new JwtAuthenticationToken(
                                        jwt,
                                        List.of(new SimpleGrantedAuthority("SCOPE_platform"))))))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
    }

    @Test
    void leaseCancelsLongExternalStreamAfterAuthorizationStampChanges() {
        properties.setAuthorizationLease(Duration.ofSeconds(1));
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(
                        Mono.just(access("current-stamp")),
                        Mono.just(access("stamp-after-revoke"))
                );

        StepVerifier.withVirtualTime(() -> service.authorizeStreamingSideEffect(
                        snapshot("current-stamp"), Flux::never))
                .thenAwait(Duration.ofSeconds(1))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
    }

    @Test
    void localRevocationSignalImmediatelyCancelsAuthorizedStream() {
        when(repository.loadEffectiveAccess(activeUser))
                .thenReturn(Mono.just(access("current-stamp")));

        StepVerifier.create(service.authorizeStreamingSideEffect(
                        snapshot("current-stamp"), Flux::never))
                .then(() -> revocations.revokeUser(userId))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify(Duration.ofSeconds(1));
    }

    @Test
    void disabledActorIsRejectedEvenWhenOldPermissionSnapshotMatches() {
        IamUserRecord disabled = user(IamUserStatus.DISABLED);
        when(repository.findById(userId)).thenReturn(Mono.just(disabled));

        StepVerifier.create(service.revalidate(snapshot("current-stamp")))
                .expectError(StaleBackgroundAuthorizationException.class)
                .verify();
    }

    private BackgroundAuthorizationSnapshot snapshot(String stamp) {
        return new BackgroundAuthorizationSnapshot(
                userId,
                stamp,
                IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE,
                AuthorizationResourceScope.instance("model:qwen"),
                now
        );
    }

    private EffectiveAccess access(String stamp) {
        return new EffectiveAccess(
                List.of(),
                Set.of(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE),
                Map.of(),
                stamp
        );
    }

    private IamUserRecord user(IamUserStatus status) {
        return new IamUserRecord(
                userId,
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "admin",
                "admin",
                "admin@example.test",
                "admin@example.test",
                "Admin",
                "hash",
                status,
                true,
                false,
                null,
                null,
                1,
                now,
                now,
                now,
                now,
                now,
                1
        );
    }

    private IamUserPrincipal principal(String stamp) {
        List<SimpleGrantedAuthority> authorities = List.of(
                new SimpleGrantedAuthority("ROLE_ADMIN"),
                new SimpleGrantedAuthority(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE)
        );
        return new IamUserPrincipal(
                userId,
                IamAccountType.HUMAN,
                IamIdentitySource.LOCAL,
                "admin",
                "Admin",
                "admin@example.test",
                "hash",
                IamUserStatus.ACTIVE,
                true,
                false,
                null,
                null,
                stamp,
                now,
                now,
                List.of("ROLE_ADMIN"),
                Set.of(IamPermissionCatalog.SYSTEM_SETTINGS_MANAGE),
                List.copyOf(authorities)
        );
    }
}
