package com.svedentsov.qa.audit.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.audit.application.AuditQueryService;
import com.svedentsov.qa.audit.application.AuditSensitiveViewService;
import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditCursorCodec;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
import com.svedentsov.qa.audit.query.AuditFacetCount;
import com.svedentsov.qa.audit.query.AuditRelatedEvent;
import com.svedentsov.qa.audit.query.AuditSummary;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import com.svedentsov.qa.audit.security.AuditQueryRateLimiter;
import com.svedentsov.qa.audit.security.AuditRecentAuthenticationPolicy;
import com.svedentsov.qa.audit.security.AuditScopeAuthorizer;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.exception.AccessDeniedException;
import com.svedentsov.qa.shared.security.RequestIdentity;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AuditQueryControllerWebTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:00Z");
    private static final RequestIdentity ADMIN = RequestIdentity.authenticated(
            "admin", "admin-id", List.of("ROLE_ADMIN"),
            List.of(IamPermissionCatalog.AUDIT_VIEW), List.of(), List.of()
    );

    @Test
    void unauthenticatedRequestGetsUniformNoStoreError() {
        Fixture fixture = fixture(Mono.empty());

        fixture.client(false).get()
                .uri("/api/v1/audit/events")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED")
                .jsonPath("$.diagnosticReference").value(value ->
                        assertThat(value.toString()).startsWith("audit-api-"));
        assertThat(fixture.repository.invocations.get()).isZero();
    }

    @Test
    void deniedAdminPermissionStopsBeforeQueryRepository() {
        Fixture fixture = fixture(Mono.error(new AccessDeniedException("denied")));

        fixture.client(true).get()
                .uri("/api/v1/audit/events?limit=10")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUDIT_ACCESS_DENIED");
        assertThat(fixture.repository.invocations.get()).isZero();
    }

    @Test
    void authorizedListAndCatalogAreReadOnlyNoStoreContracts() {
        Fixture fixture = fixture(Mono.empty());

        fixture.client(true).get()
                .uri(uriBuilder -> uriBuilder.path("/api/v1/audit/events")
                        .queryParam("from", "2026-07-15T10:00:00Z")
                        .queryParam("to", "2026-07-16T10:00:00Z")
                        .build())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.items.length()").isEqualTo(0)
                .jsonPath("$.snapshotAt").isEqualTo("2026-07-16T10:00:00Z")
                .jsonPath("$.appliedFilters.from").isEqualTo("2026-07-15T10:00:00Z");

        fixture.client(true).get()
                .uri("/api/v1/audit/event-types")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$[0].eventType").exists();
        assertThat(fixture.repository.invocations.get()).isEqualTo(1);
    }

    @Test
    void uiCapabilityIsFailClosedByDefaultWhileServerPermissionRemainsExplicit() {
        Fixture fixture = fixture(Mono.empty(), false);

        fixture.client(true).get()
                .uri("/api/v1/audit/capabilities")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.uiEnabled").isEqualTo(false)
                .jsonPath("$.view").isEqualTo(true)
                .jsonPath("$.export").isEqualTo(false);
    }

    @Test
    void disabledUiRolloutStopsEveryReadSurfaceBeforeDataAccess() {
        Fixture fixture = fixture(Mono.empty(), false);
        String eventId = fixture.repository.detailEvent.eventId().toString();
        List<String> getUris = List.of(
                "/api/v1/audit/events",
                "/api/v1/audit/events/" + eventId,
                "/api/v1/audit/events/" + eventId + "/related",
                "/api/v1/audit/facets",
                "/api/v1/audit/summary",
                "/api/v1/audit/events/new",
                "/api/v1/audit/event-types"
        );

        for (String uri : getUris) {
            fixture.client(true).get().uri(uri)
                    .exchange()
                    .expectStatus().isForbidden()
                    .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                    .expectBody().jsonPath("$.code").isEqualTo("AUDIT_ACCESS_DENIED");
        }
        fixture.clientWithAuthentication(NOW.minusSeconds(60)).post()
                .uri("/api/v1/audit/events/" + eventId + "/sensitive-view")
                .exchange()
                .expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("AUDIT_ACCESS_DENIED");

        assertThat(fixture.repository.invocations.get()).isZero();
        verifyNoInteractions(fixture.writer);
    }

    @Test
    void malformedFilterUsesStableAuditErrorInsteadOfFrameworkDetails() {
        Fixture fixture = fixture(Mono.empty());

        fixture.client(true).get()
                .uri("/api/v1/audit/events?projectId=not-a-uuid")
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUDIT_FILTER_INVALID")
                .jsonPath("$.message").isEqualTo("Параметры фильтра аудита недопустимы.");
    }

    @Test
    void extendedReadsUseTheSameAuthorizedNoStoreBoundary() {
        Fixture fixture = fixture(Mono.empty());
        String fromTo = "?from=2026-07-15T10:00:00Z&to=2026-07-16T10:00:00Z";

        fixture.client(true).get().uri("/api/v1/audit/facets" + fromTo)
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");
        fixture.client(true).get().uri("/api/v1/audit/summary" + fromTo)
                .exchange().expectStatus().isOk();
        fixture.client(true).get()
                .uri("/api/v1/audit/events/new?sinceSnapshot=2026-07-16T09:59:00Z")
                .exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.hasNewEvents").isEqualTo(false);
        fixture.client(true).get()
                .uri("/api/v1/audit/events/" + fixture.repository.detailEvent.eventId() + "/related?limit=10")
                .exchange().expectStatus().isOk()
                .expectBody().jsonPath("$.items.length()").isEqualTo(0);
    }

    @Test
    void sensitiveViewRequiresFreshIamAuthenticationAndCompletesSelfAudit() {
        Fixture fixture = fixture(Mono.empty());
        String uri = "/api/v1/audit/events/" + fixture.repository.detailEvent.eventId() + "/sensitive-view";

        fixture.clientWithAuthentication(NOW.minusSeconds(60)).post().uri(uri)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.restrictedFieldsOmitted").isEqualTo(false)
                .jsonPath("$.metadata.failureCode").isEqualTo("INVALID_CREDENTIALS");
        verify(fixture.writer).append(any(), any());

        Fixture stale = fixture(Mono.empty());
        stale.clientWithAuthentication(NOW.minusSeconds(301)).post()
                .uri("/api/v1/audit/events/" + stale.repository.detailEvent.eventId() + "/sensitive-view")
                .exchange()
                .expectStatus().isForbidden()
                .expectBody().jsonPath("$.code").isEqualTo("RECENT_AUTH_REQUIRED");
    }

    private Fixture fixture(Mono<Void> permissionDecision) {
        return fixture(permissionDecision, true);
    }

    private Fixture fixture(Mono<Void> permissionDecision, boolean uiEnabled) {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(permissionDecision);
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW_SENSITIVE))
                .thenReturn(permissionDecision);
        when(permissions.can(IamPermissionCatalog.AUDIT_VIEW_SENSITIVE)).thenReturn(Mono.just(false));
        when(permissions.can(IamPermissionCatalog.AUDIT_EXPORT)).thenReturn(Mono.just(false));
        when(permissions.can(IamPermissionCatalog.AUDIT_ADMIN)).thenReturn(Mono.just(false));
        when(permissions.can(IamPermissionCatalog.AGENTOPS_VIEW)).thenReturn(Mono.just(false));
        CountingRepository repository = new CountingRepository();
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        AuditFieldPolicy fieldPolicy = new AuditFieldPolicy();
        AuditQueryService service = new AuditQueryService(
                repository,
                new AuditCursorCodec(
                        mapper, "audit-query-controller-test-secret-at-least-32-bytes",
                        Duration.ofMinutes(15), clock
                ),
                fieldPolicy,
                clock
        );
        SecurityContextAccessor securityContext = new SecurityContextAccessor("");
        AuditScopeAuthorizer scopes = new AuditScopeAuthorizer(securityContext, permissions);
        AuditEventWriter writer = mock(AuditEventWriter.class);
        when(writer.append(any(), any())).thenReturn(Mono.empty());
        AuditSensitiveViewService sensitiveViews = new AuditSensitiveViewService(
                repository, writer, new AuditTrustedContextResolver(securityContext), fieldPolicy,
                Duration.ofSeconds(5), clock
        );
        AuditQueryController controller = new AuditQueryController(
                service, scopes, permissions, sensitiveViews,
                new AuditTargetDeepLinkService(permissions, new AuditTargetReferenceProbe() {
                    @Override
                    public Mono<Boolean> agentOpsRunExists(UUID runId) {
                        return Mono.just(false);
                    }

                    @Override
                    public Mono<Boolean> trajectoryExists(UUID sessionId) {
                        return Mono.just(false);
                    }
                }),
                new AuditRecentAuthenticationPolicy(Duration.ofMinutes(5), clock),
                new AuditQueryRateLimiter(false, 100, 10, Duration.ofMinutes(1), 100, clock),
                uiEnabled, false
        );
        return new Fixture(controller, repository, writer);
    }

    private record Fixture(
            AuditQueryController controller,
            CountingRepository repository,
            AuditEventWriter writer
    ) {
        WebTestClient client(boolean authenticated) {
            WebTestClient.ControllerSpec spec = WebTestClient.bindToController(controller)
                    .controllerAdvice(new AuditApiExceptionHandler());
            if (authenticated) {
                spec.webFilter((exchange, chain) -> chain.filter(exchange)
                        .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ADMIN)));
            }
            return spec.build();
        }

        WebTestClient clientWithAuthentication(Instant authenticatedAt) {
            WebTestClient.ControllerSpec spec = WebTestClient.bindToController(controller)
                    .controllerAdvice(new AuditApiExceptionHandler());
            com.svedentsov.qa.iam.security.IamUserPrincipal principal =
                    mock(com.svedentsov.qa.iam.security.IamUserPrincipal.class);
            when(principal.isEnabled()).thenReturn(true);
            when(principal.authenticatedAt()).thenReturn(authenticatedAt);
            UsernamePasswordAuthenticationToken authentication =
                    UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of());
            spec.webFilter((exchange, chain) -> chain.filter(exchange.mutate()
                            .principal(Mono.just(authentication)).build())
                    .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, ADMIN)));
            return spec.build();
        }
    }

    private static final class CountingRepository implements AuditQueryRepository {
        private final AtomicInteger invocations = new AtomicInteger();
        private final AuditQueryEvent detailEvent;

        private CountingRepository() {
            detailEvent = mock(AuditQueryEvent.class);
            when(detailEvent.eventId()).thenReturn(UUID.randomUUID());
            when(detailEvent.eventType()).thenReturn("auth.login.failed");
            when(detailEvent.dataClassification()).thenReturn("SENSITIVE");
            when(detailEvent.resourceScopeType()).thenReturn("INSTANCE");
            when(detailEvent.metadata()).thenReturn(
                    com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode()
                            .put("failureCode", "INVALID_CREDENTIALS")
            );
        }

        @Override
        public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
            invocations.incrementAndGet();
            return Mono.just(List.of());
        }

        @Override
        public Mono<AuditQueryEvent> findById(java.util.UUID eventId, AuditAuthorizedScope scope) {
            invocations.incrementAndGet();
            return detailEvent.eventId().equals(eventId) ? Mono.just(detailEvent) : Mono.empty();
        }

        @Override
        public Mono<List<AuditRelatedEvent>> findRelated(UUID eventId, int limit, AuditAuthorizedScope scope) {
            invocations.incrementAndGet();
            return Mono.just(List.of());
        }

        @Override
        public Mono<List<AuditFacetCount>> facets(
                com.svedentsov.qa.audit.query.AuditQueryFilter filter,
                AuditAuthorizedScope scope
        ) {
            invocations.incrementAndGet();
            return Mono.just(List.of());
        }

        @Override
        public Mono<AuditSummary> summary(
                com.svedentsov.qa.audit.query.AuditQueryFilter filter,
                AuditAuthorizedScope scope
        ) {
            invocations.incrementAndGet();
            return Mono.just(new AuditSummary(0, 0, 0, 0, 0, 0));
        }

        @Override
        public Mono<Instant> newestRecordedAfter(
                com.svedentsov.qa.audit.query.AuditQueryFilter filter,
                Instant sinceSnapshot,
                Instant checkedAt,
                AuditAuthorizedScope scope
        ) {
            invocations.incrementAndGet();
            return Mono.empty();
        }
    }
}
