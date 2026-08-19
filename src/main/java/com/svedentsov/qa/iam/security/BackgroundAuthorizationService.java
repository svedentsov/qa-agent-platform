package com.svedentsov.qa.iam.security;

import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.EffectiveAccess;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.domain.IamRoleCodes;
import com.svedentsov.qa.iam.domain.IamUserRecord;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.domain.PermissionAudience;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.shared.security.RequestIdentity;
import org.reactivestreams.Publisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Captures a queued human actor and revalidates it from PostgreSQL before execution.
 * A snapshot is evidence and an audit coordinate, never an authorization decision.
 */
@Service
public class BackgroundAuthorizationService {

    private final IamIdentityRepository identityRepository;
    private final IamSecurityProperties properties;
    private final IamSecurityMetrics metrics;
    private final Clock clock;
    private final LocalAuthorizationRevocationBus revocations;

    @Autowired
    public BackgroundAuthorizationService(
            IamIdentityRepository identityRepository,
            IamSecurityProperties properties,
            IamSecurityMetrics metrics,
            LocalAuthorizationRevocationBus revocations
    ) {
        this(identityRepository, properties, metrics, Clock.systemUTC(), revocations);
    }

    BackgroundAuthorizationService(
            IamIdentityRepository identityRepository,
            IamSecurityProperties properties,
            IamSecurityMetrics metrics,
            Clock clock
    ) {
        this(identityRepository, properties, metrics, clock, new LocalAuthorizationRevocationBus());
    }

    BackgroundAuthorizationService(
            IamIdentityRepository identityRepository,
            IamSecurityProperties properties,
            IamSecurityMetrics metrics,
            Clock clock,
            LocalAuthorizationRevocationBus revocations
    ) {
        this.identityRepository = Objects.requireNonNull(identityRepository, "identityRepository");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.metrics = metrics;
        this.clock = Objects.requireNonNull(clock, "clock");
        this.revocations = Objects.requireNonNull(revocations, "revocations");
    }

    public Mono<BackgroundAuthorizationSnapshot> capture(
            String requiredPermission,
            AuthorizationResourceScope resourceScope
    ) {
        String permission = requireHumanPermission(requiredPermission);
        Objects.requireNonNull(resourceScope, "resourceScope");
        return ReactiveSecurityContextHolder.getContext()
                .map(context -> context.getAuthentication())
                .filter(this::authenticated)
                .map(Authentication::getPrincipal)
                .filter(IamUserPrincipal.class::isInstance)
                .cast(IamUserPrincipal.class)
                .map(principal -> new BackgroundAuthorizationSnapshot(
                        principal.userId(),
                        principal.authorizationStamp(),
                        permission,
                        resourceScope,
                        clock.instant()
                ))
                .flatMap(snapshot -> revalidate(snapshot).thenReturn(snapshot))
                .switchIfEmpty(Mono.error(StaleBackgroundAuthorizationException::new));
    }

    /**
     * Captures either a database-backed local session or a self-contained external JWT.
     * JWT leases remain authoritative only until token expiry and are never resolved through local IAM grants.
     */
    public Mono<BackgroundAuthorizationLease> captureLease(
            String requiredPermission,
            AuthorizationResourceScope resourceScope
    ) {
        String permission = requireHumanPermission(requiredPermission);
        Objects.requireNonNull(resourceScope, "resourceScope");
        return Mono.deferContextual(context -> {
            RequestIdentity requestIdentity = context.getOrDefault(RequestIdentity.CONTEXT_KEY, null);
            if (requestIdentity != null
                    && requestIdentity.trustLevel() == RequestIdentity.TrustLevel.SERVER_FIXED) {
                BackgroundAuthorizationLease lease = BackgroundAuthorizationLease.external(
                        requestIdentity,
                        permission,
                        resourceScope,
                        clock.instant().plus(properties.getAuthorizationLease()),
                        clock.instant()
                );
                return authorizedIdentity(lease).thenReturn(lease);
            }
            return captureAuthenticatedLease(permission, resourceScope);
        });
    }

    private Mono<BackgroundAuthorizationLease> captureAuthenticatedLease(
            String permission,
            AuthorizationResourceScope resourceScope
    ) {
        return ReactiveSecurityContextHolder.getContext()
                .map(context -> context.getAuthentication())
                .filter(this::authenticated)
                .flatMap(authentication -> {
                    if (authentication.getPrincipal() instanceof IamUserPrincipal principal) {
                        BackgroundAuthorizationSnapshot snapshot = new BackgroundAuthorizationSnapshot(
                                principal.userId(),
                                principal.authorizationStamp(),
                                permission,
                                resourceScope,
                                clock.instant()
                        );
                        return authorizedHuman(snapshot)
                                .thenReturn(BackgroundAuthorizationLease.local(snapshot));
                    }
                    if (authentication instanceof JwtAuthenticationToken jwtAuthentication) {
                        BackgroundAuthorizationLease lease = externalLease(
                                jwtAuthentication,
                                permission,
                                resourceScope
                        );
                        return authorizedIdentity(lease).thenReturn(lease);
                    }
                    return Mono.error(StaleBackgroundAuthorizationException::new);
                })
                .switchIfEmpty(Mono.error(StaleBackgroundAuthorizationException::new));
    }

    public Mono<Void> revalidate(BackgroundAuthorizationSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        return authorizedHuman(snapshot).then();
    }

    public Mono<Void> revalidate(BackgroundAuthorizationLease lease) {
        Objects.requireNonNull(lease, "lease");
        return authorizedIdentity(lease).then();
    }

    /** Returns the already validated snapshot inherited by nested work, if any. */
    public Mono<BackgroundAuthorizationSnapshot> currentSnapshot() {
        return Mono.deferContextual(context -> context.hasKey(BackgroundAuthorizationSnapshot.class)
                ? Mono.just(context.get(BackgroundAuthorizationSnapshot.class))
                : Mono.empty());
    }

    public Mono<BackgroundAuthorizationLease> currentLease() {
        return Mono.deferContextual(context -> context.hasKey(BackgroundAuthorizationLease.class)
                ? Mono.just(context.get(BackgroundAuthorizationLease.class))
                : Mono.empty());
    }

    private Mono<AuthorizedHuman> authorizedHuman(BackgroundAuthorizationSnapshot snapshot) {
        Mono<AuthorizedHuman> decision = Mono.defer(() -> identityRepository.findById(snapshot.actorUserId())
                .filter(this::eligibleHuman)
                .flatMap(user -> Mono.zip(
                                identityRepository.loadEffectiveAccess(user)
                                        .filter(access -> access.authorizationStamp()
                                                .equals(snapshot.authorizationStamp()))
                                        .filter(access -> permissionStillAllowed(
                                                access, snapshot.requiredPermission())),
                                identityRepository.findActiveProjectIds(user.id())
                                        .map(UUID::toString)
                                        .collectList()
                        )
                        .flatMap(parts -> resourceScopeStillAllowed(
                                        snapshot, user, parts.getT1())
                                .filter(Boolean.TRUE::equals)
                                .map(ignored -> new AuthorizedHuman(
                                        user, parts.getT1(), parts.getT2()))))
                .switchIfEmpty(Mono.error(StaleBackgroundAuthorizationException::new))
        );
        return decision
                .doOnNext(ignored -> record(true))
                .doOnError(ignored -> record(false));
    }

    /** Revalidates immediately before a single side effect. The supplier is never called on denial. */
    public <T> Mono<T> authorizeSideEffect(
            BackgroundAuthorizationSnapshot snapshot,
            Supplier<? extends Mono<T>> sideEffect
    ) {
        Objects.requireNonNull(sideEffect, "sideEffect");
        return authorizedHuman(snapshot)
                .flatMap(authorized -> Mono.defer(() -> Objects.requireNonNull(
                                sideEffect.get(), "sideEffect result"))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                requestIdentity(authorized))
                                .put(BackgroundAuthorizationSnapshot.class, snapshot)));
    }

    public <T> Mono<T> authorizeSideEffect(
            BackgroundAuthorizationLease lease,
            Supplier<? extends Mono<T>> sideEffect
    ) {
        Objects.requireNonNull(sideEffect, "sideEffect");
        return authorizedIdentity(lease)
                .flatMap(identity -> Mono.defer(() -> Objects.requireNonNull(
                                sideEffect.get(), "sideEffect result"))
                        .contextWrite(context -> withLeaseContext(context, lease, identity)));
    }

    /**
     * Revalidates before subscription and maintains a database-backed lease for a long external stream.
     * A revocation errors the watchdog and cancels the external publisher within the configured <=30s SLA.
     */
    public <T> Flux<T> authorizeStreamingSideEffect(
            BackgroundAuthorizationSnapshot snapshot,
            Supplier<? extends Publisher<T>> sideEffect
    ) {
        Objects.requireNonNull(sideEffect, "sideEffect");
        Flux<Void> revocationWatchdog = revocationWatchdog(snapshot);
        return authorizedHuman(snapshot)
                .flatMapMany(authorized -> Flux.defer(() -> Flux.from(Objects.requireNonNull(
                                sideEffect.get(), "sideEffect result")))
                        .contextWrite(context -> context.put(
                                RequestIdentity.CONTEXT_KEY,
                                requestIdentity(authorized))
                                .put(BackgroundAuthorizationSnapshot.class, snapshot)))
                .takeUntilOther(revocationWatchdog);
    }

    public <T> Flux<T> authorizeStreamingSideEffect(
            BackgroundAuthorizationLease lease,
            Supplier<? extends Publisher<T>> sideEffect
    ) {
        Objects.requireNonNull(sideEffect, "sideEffect");
        Flux<Void> revocationWatchdog = revocationWatchdog(lease);
        return authorizedIdentity(lease)
                .flatMapMany(identity -> Flux.defer(() -> Flux.from(Objects.requireNonNull(
                                sideEffect.get(), "sideEffect result")))
                        .contextWrite(context -> withLeaseContext(context, lease, identity)))
                .takeUntilOther(revocationWatchdog);
    }

    private Flux<Void> revocationWatchdog(BackgroundAuthorizationSnapshot snapshot) {
        Flux<Void> periodic = Mono.defer(() -> revalidate(snapshot))
                .delaySubscription(properties.getAuthorizationLease())
                .repeat();
        Flux<Void> local = revocations.nextFor(snapshot.actorUserId())
                .flatMapMany(ignored -> Flux.error(new StaleBackgroundAuthorizationException()));
        return Flux.merge(periodic, local);
    }

    private Flux<Void> revocationWatchdog(BackgroundAuthorizationLease lease) {
        Flux<Void> periodic = Mono.defer(() -> revalidate(lease))
                .delaySubscription(properties.getAuthorizationLease())
                .repeat();
        if (!lease.local()) {
            return periodic;
        }
        Flux<Void> local = revocations.nextFor(lease.localSnapshot().actorUserId())
                .flatMapMany(ignored -> Flux.error(new StaleBackgroundAuthorizationException()));
        return Flux.merge(periodic, local);
    }

    private reactor.util.context.Context withLeaseContext(
            reactor.util.context.Context context,
            BackgroundAuthorizationLease lease,
            RequestIdentity identity
    ) {
        reactor.util.context.Context updated = context
                .put(RequestIdentity.CONTEXT_KEY, identity)
                .put(BackgroundAuthorizationLease.class, lease);
        return lease.local()
                ? updated.put(BackgroundAuthorizationSnapshot.class, lease.localSnapshot())
                : updated;
    }

    private Mono<RequestIdentity> authorizedIdentity(BackgroundAuthorizationLease lease) {
        Objects.requireNonNull(lease, "lease");
        if (lease.local()) {
            return authorizedHuman(lease.localSnapshot()).map(this::requestIdentity);
        }
        Mono<RequestIdentity> decision = Mono.fromSupplier(() -> {
            RequestIdentity identity = lease.externalIdentity();
            if (!clock.instant().isBefore(lease.expiresAt())
                    || !externalPermissionStillAllowed(identity, lease.requiredPermission())
                    || !externalResourceScopeStillAllowed(identity, lease.resourceScope())) {
                throw new StaleBackgroundAuthorizationException();
            }
            return identity;
        });
        return decision
                .doOnNext(ignored -> record(true))
                .doOnError(ignored -> record(false));
    }

    private BackgroundAuthorizationLease externalLease(
            JwtAuthenticationToken authentication,
            String permission,
            AuthorizationResourceScope resourceScope
    ) {
        Map<String, Object> claims = authentication.getToken().getClaims();
        String username = firstText(stringClaim(claims, "preferred_username"), authentication.getName());
        String userId = firstText(stringClaim(claims, "sub"), username);
        RequestIdentity identity = RequestIdentity.authenticated(
                username,
                userId,
                stringListClaim(claims, "roles"),
                stringListClaim(claims, "permissions"),
                stringListClaim(claims, "project_ids"),
                stringListClaim(claims, "tenant_ids")
        );
        Instant expiresAt = authentication.getToken().getExpiresAt();
        if (expiresAt == null || !clock.instant().isBefore(expiresAt)) {
            throw new StaleBackgroundAuthorizationException();
        }
        return BackgroundAuthorizationLease.external(
                identity,
                permission,
                resourceScope,
                expiresAt,
                clock.instant()
        );
    }

    private boolean externalPermissionStillAllowed(RequestIdentity identity, String requiredPermission) {
        Set<String> normalized = new LinkedHashSet<>();
        identity.authorities().stream()
                .filter(Objects::nonNull)
                .map(value -> value.trim().toUpperCase(Locale.ROOT))
                .filter(value -> !value.isBlank())
                .forEach(normalized::add);
        if (normalized.contains(IamRoleCodes.ROLE_ADMIN)) {
            return true;
        }
        if (IamPermissionCatalog.PLATFORM_USE.equals(requiredPermission)) {
            return true;
        }
        if (normalized.contains(requiredPermission)) {
            return true;
        }
        LinkedHashSet<String> effective = new LinkedHashSet<>();
        normalized.stream()
                .filter(IamPermissionCatalog.codes()::contains)
                .forEach(code -> effective.addAll(IamPermissionCatalog.expandDependencies(Set.of(code))));
        return effective.contains(requiredPermission);
    }

    private boolean externalResourceScopeStillAllowed(
            RequestIdentity identity,
            AuthorizationResourceScope scope
    ) {
        return switch (scope.kind()) {
            case INSTANCE -> true;
            case OWNER -> Objects.equals(identity.userId(), scope.identifier());
            case PROJECT -> identity.projectIds().contains(scope.identifier());
            case TENANT -> identity.tenantIds().contains(scope.identifier());
        };
    }

    private List<String> stringListClaim(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        if (value instanceof Collection<?> values) {
            return values.stream().map(String::valueOf).toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private String stringClaim(Map<String, Object> claims, String name) {
        Object value = claims.get(name);
        return value == null ? null : String.valueOf(value);
    }

    private String firstText(String first, String second) {
        return first != null && !first.isBlank() ? first : second;
    }

    private RequestIdentity requestIdentity(AuthorizedHuman authorized) {
        IamUserRecord user = authorized.user();
        EffectiveAccess access = authorized.access();
        return RequestIdentity.authenticated(
                user.username(),
                user.id().toString(),
                access.roleCodes().stream().sorted().toList(),
                access.permissions().stream().sorted().toList(),
                authorized.projectIds(),
                java.util.List.of()
        );
    }

    private boolean authenticated(Authentication authentication) {
        return authentication != null && authentication.isAuthenticated();
    }

    private boolean eligibleHuman(IamUserRecord user) {
        return user.status() == IamUserStatus.ACTIVE
                && user.accountType() == IamAccountType.HUMAN
                && user.identitySource() == IamIdentitySource.LOCAL
                && user.interactiveLoginAllowed();
    }

    private boolean permissionStillAllowed(EffectiveAccess access, String requiredPermission) {
        return access.permissions().contains(requiredPermission);
    }

    private Mono<Boolean> resourceScopeStillAllowed(
            BackgroundAuthorizationSnapshot snapshot,
            IamUserRecord user,
            EffectiveAccess access
    ) {
        AuthorizationResourceScope scope = snapshot.resourceScope();
        return switch (scope.kind()) {
            case INSTANCE -> Mono.just(true);
            case OWNER -> Mono.just(ownerMatches(
                    snapshot.actorUserId(), scope.identifier()));
            case PROJECT -> projectScopeStillAllowed(user, access, scope.identifier());
            case TENANT -> Mono.just(false);
        };
    }

    private Mono<Boolean> projectScopeStillAllowed(
            IamUserRecord user,
            EffectiveAccess access,
            String projectIdentifier
    ) {
        try {
            UUID projectId = UUID.fromString(projectIdentifier);
            boolean administrator = access.roleCodes().contains(IamRoleCodes.ADMIN)
                    || access.roleCodes().contains(IamRoleCodes.ROLE_ADMIN);
            return identityRepository.hasProjectAccess(
                    user.id(), user.username(), administrator, projectId);
        } catch (IllegalArgumentException invalidProject) {
            return Mono.just(false);
        }
    }

    private boolean ownerMatches(UUID actorUserId, String ownerIdentifier) {
        try {
            return actorUserId.equals(UUID.fromString(ownerIdentifier));
        } catch (IllegalArgumentException invalidOwner) {
            return false;
        }
    }

    private String requireHumanPermission(String value) {
        BackgroundAuthorizationSnapshot probe = new BackgroundAuthorizationSnapshot(
                new UUID(0, 0), "probe", value,
                AuthorizationResourceScope.instance("permission-validation"), Instant.EPOCH
        );
        if (IamPermissionCatalog.requireDefinition(probe.requiredPermission()).audience()
                != PermissionAudience.HUMAN) {
            throw new IllegalArgumentException("Queued human operations require a HUMAN permission");
        }
        return probe.requiredPermission();
    }

    private void record(boolean allowed) {
        if (metrics != null) {
            metrics.backgroundAuthorization(allowed);
        }
    }

    private record AuthorizedHuman(
            IamUserRecord user,
            EffectiveAccess access,
            List<String> projectIds
    ) {
        private AuthorizedHuman {
            projectIds = List.copyOf(projectIds);
        }
    }
}
