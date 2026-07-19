package com.svedentsov.qa.audit.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.svedentsov.qa.audit.application.AuditEventWriter;
import com.svedentsov.qa.audit.application.AuditQueryService;
import com.svedentsov.qa.audit.application.AuditSensitiveViewService;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.query.AuditAuthorizedScope;
import com.svedentsov.qa.audit.query.AuditCursorCodec;
import com.svedentsov.qa.audit.query.AuditFacetCount;
import com.svedentsov.qa.audit.query.AuditQueryEvent;
import com.svedentsov.qa.audit.query.AuditQueryFilter;
import com.svedentsov.qa.audit.query.AuditQueryRepository;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuditApiSecurityMatrixWebTest {

    private static final Instant NOW = Instant.parse("2026-07-16T10:00:30Z");
    private static final RequestIdentity ADMIN = RequestIdentity.authenticated(
            "real-admin", "server-admin-id", List.of("ROLE_ADMIN"),
            List.of(IamPermissionCatalog.AUDIT_VIEW, IamPermissionCatalog.AUDIT_VIEW_SENSITIVE),
            List.of(), List.of()
    );
    private static final String WINDOW = "?from=2026-07-15T10:00:30Z&to=2026-07-16T10:00:30Z";

    @Test
    void everyOrdinaryEndpointDeniesDirectCallsBeforeRepositoryAccess() {
        MatrixRepository repository = new MatrixRepository();
        Fixture fixture = fixture(repository, deniedViewPermissions(), limiter(false), Duration.ofSeconds(1));
        List<String> endpoints = List.of(
                "/api/v1/audit/events" + WINDOW,
                "/api/v1/audit/events/" + repository.event.eventId(),
                "/api/v1/audit/events/" + repository.event.eventId() + "/related",
                "/api/v1/audit/facets" + WINDOW,
                "/api/v1/audit/summary" + WINDOW,
                "/api/v1/audit/events/new?sinceSnapshot=2026-07-16T10:00:00Z",
                "/api/v1/audit/event-types"
        );

        endpoints.forEach(endpoint -> fixture.client().get().uri(endpoint)
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUDIT_ACCESS_DENIED"));

        assertThat(repository.calls).isEmpty();
    }

    @Test
    void sensitiveEndpointRequiresBaseViewAndSensitivePermissionBeforeReading() {
        MatrixRepository repository = new MatrixRepository();
        PermissionDecisionService permissions = permissions();
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(Mono.empty());
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW_SENSITIVE))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));
        Fixture fixture = fixture(repository, permissions, limiter(false), Duration.ofSeconds(1));

        fixture.client().post()
                .uri("/api/v1/audit/events/" + repository.event.eventId() + "/sensitive-view")
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody().jsonPath("$.code").isEqualTo("AUDIT_ACCESS_DENIED");

        assertThat(repository.calls).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "category=NOT_A_CATEGORY",
            "eventType=unknown.event.type",
            "outcome=NOT_AN_OUTCOME",
            "severity=NOT_A_SEVERITY",
            "actorType=NOT_AN_ACTOR",
            "projectId=not-a-uuid",
            "traceId=short",
            "limit=0",
            "limit=101",
            "limit=not-a-number",
            "arbitraryGroupBy=actorId",
            "from=2026-06-01T00:00:00Z&to=2026-07-16T10:00:30Z",
            "from=2026-07-16T10:00:30Z&to=2026-07-16T10:00:30Z",
            "from=2026-07-15T10:00:30%2B03:00",
            "from=2026-07-15T10:00:30Z&from=2026-07-15T11:00:30Z"
    })
    void invalidEnumsIdsDatesPeriodsAndPageSizesUseOneStableContract(String query) {
        MatrixRepository repository = new MatrixRepository();
        Fixture fixture = fixture(repository, allowedPermissions(), limiter(false), Duration.ofSeconds(1));

        fixture.client().get().uri("/api/v1/audit/events?" + query)
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUDIT_FILTER_INVALID")
                .jsonPath("$.diagnosticReference").value(value ->
                        assertThat(value.toString()).startsWith("audit-api-"));
        assertThat(repository.calls).isEmpty();
    }

    @Test
    void listDetailRelatedFacetsSummaryAndProbeUseExactlyTheSameServerScope() {
        MatrixRepository repository = new MatrixRepository();
        Fixture fixture = fixture(repository, allowedPermissions(), limiter(false), Duration.ofSeconds(1));

        fixture.client().get().uri("/api/v1/audit/events" + WINDOW)
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");
        fixture.client().get().uri("/api/v1/audit/events/" + repository.event.eventId())
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");
        fixture.client().get()
                .uri("/api/v1/audit/events/" + repository.event.eventId() + "/related?limit=10")
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");
        fixture.client().get().uri("/api/v1/audit/facets" + WINDOW)
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");
        fixture.client().get().uri("/api/v1/audit/summary" + WINDOW)
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");
        fixture.client().get()
                .uri("/api/v1/audit/events/new?sinceSnapshot=2026-07-16T10:00:00Z")
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");

        assertThat(repository.calls)
                .extracting(Call::operation)
                .contains("list", "detail", "related", "facets", "summary", "newest");
        assertThat(repository.calls)
                .extracting(Call::scope)
                .allSatisfy(scope -> {
                    assertThat(scope.subjectId()).isEqualTo("server-admin-id");
                    assertThat(scope.mode()).isEqualTo(AuditAuthorizedScope.Mode.INSTANCE_ADMIN);
                    assertThat(scope.canonical()).isEqualTo(repository.calls.getFirst().scope().canonical());
                });
    }

    @Test
    void hiddenAndUnknownIdentifiersHaveTheSameResponseAndRelatedNeverTraversesHiddenAnchor() {
        MatrixRepository repository = new MatrixRepository();
        repository.detailVisible = false;
        Fixture fixture = fixture(repository, allowedPermissions(), limiter(false), Duration.ofSeconds(1));
        UUID unknown = UUID.randomUUID();

        for (UUID eventId : List.of(repository.event.eventId(), unknown)) {
            fixture.client().get().uri("/api/v1/audit/events/" + eventId)
                    .exchange()
                    .expectStatus().isNotFound()
                    .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                    .expectBody()
                    .jsonPath("$.code").isEqualTo("AUDIT_EVENT_NOT_FOUND");
            fixture.client().get().uri("/api/v1/audit/events/" + eventId + "/related")
                    .exchange()
                    .expectStatus().isNotFound()
                    .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                    .expectBody()
                    .jsonPath("$.code").isEqualTo("AUDIT_EVENT_NOT_FOUND");
        }

        assertThat(repository.calls).noneMatch(call -> call.operation().equals("related"));
    }

    @Test
    void clientIdentityAndProxyHeadersCannotChangeSubjectAndProjectIdOnlyNarrowsTheQuery() {
        MatrixRepository repository = new MatrixRepository();
        Fixture fixture = fixture(repository, allowedPermissions(), limiter(false), Duration.ofSeconds(1));
        UUID requestedProject = UUID.randomUUID();

        fixture.client().get()
                .uri("/api/v1/audit/events" + WINDOW + "&projectId=" + requestedProject)
                .header("X-User-Name", "attacker")
                .header("X-User-Id", "attacker-id")
                .header("X-User-Roles", "ROLE_ADMIN")
                .header("X-Forwarded-For", "203.0.113.99")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.appliedFilters.projectId").isEqualTo(requestedProject.toString());

        assertThat(repository.pageRequests).singleElement()
                .satisfies(request -> assertThat(request.filter().projectId()).isEqualTo(requestedProject));
        assertThat(repository.calls).allSatisfy(call -> {
            assertThat(call.scope().subjectId()).isEqualTo("server-admin-id");
            assertThat(call.scope().mode()).isEqualTo(AuditAuthorizedScope.Mode.INSTANCE_ADMIN);
            assertThat(call.scope().canonical()).doesNotContain(
                    "attacker", "203.0.113.99", requestedProject.toString()
            );
        });
    }

    @Test
    void repeatedReadsFromDifferentSubjectsAreNotSharedThroughAResponseCache() {
        MatrixRepository repository = new MatrixRepository();
        Fixture fixture = fixture(repository, allowedPermissions(), limiter(false), Duration.ofSeconds(1));
        RequestIdentity secondAdmin = RequestIdentity.authenticated(
                "second-admin", "second-admin-id", List.of("ROLE_ADMIN"),
                List.of(IamPermissionCatalog.AUDIT_VIEW), List.of(), List.of()
        );
        String endpoint = "/api/v1/audit/events/" + repository.event.eventId();

        fixture.client(ADMIN).get().uri(endpoint)
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");
        fixture.client(secondAdmin).get().uri(endpoint)
                .exchange().expectStatus().isOk()
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*");

        assertThat(repository.calls).extracting(call -> call.scope().subjectId())
                .containsExactly("server-admin-id", "second-admin-id");
        assertThat(repository.calls).extracting(call -> call.scope().canonical())
                .doesNotHaveDuplicates();
    }

    @Test
    void rateLimitReturnsStableNoStoreContractAndDoesNotReachRepositoryAgain() {
        MatrixRepository repository = new MatrixRepository();
        AuditQueryRateLimiter limiter = new AuditQueryRateLimiter(
                true, 1, 1, Duration.ofMinutes(1), 10,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
        Fixture fixture = fixture(repository, allowedPermissions(), limiter, Duration.ofSeconds(1));

        fixture.client().get().uri("/api/v1/audit/events" + WINDOW)
                .exchange().expectStatus().isOk();
        int callsAfterFirstRequest = repository.calls.size();
        fixture.client().get().uri("/api/v1/audit/events" + WINDOW)
                .exchange()
                .expectStatus().isEqualTo(429)
                .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, "30")
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUDIT_QUERY_RATE_LIMITED")
                .jsonPath("$.diagnosticReference").value(value ->
                        assertThat(value.toString()).startsWith("audit-api-"));
        assertThat(repository.calls).hasSize(callsAfterFirstRequest);
    }

    @Test
    void sourceFailureAndTimeoutUseTheSameNonLeaking503Contract() {
        MatrixRepository failed = new MatrixRepository();
        failed.page = Mono.error(new IllegalStateException("postgres password=must-not-leak"));
        assertIncomplete(fixture(
                failed, allowedPermissions(), limiter(false), Duration.ofSeconds(1)
        ));

        MatrixRepository timedOut = new MatrixRepository();
        timedOut.page = Mono.never();
        assertIncomplete(fixture(
                timedOut, allowedPermissions(), limiter(false), Duration.ofMillis(10)
        ));
    }

    @Test
    void htmlAndCrLfSnapshotsRemainJsonDataAndCannotInjectResponseHeaders() throws Exception {
        MatrixRepository repository = new MatrixRepository();
        repository.event = event("<script>alert(1)</script>\r\nX-Forged: yes");
        Fixture fixture = fixture(repository, allowedPermissions(), limiter(false), Duration.ofSeconds(1));

        fixture.client().get().uri("/api/v1/audit/events/" + repository.event.eventId())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectHeader().doesNotExist("X-Forged")
                .expectBody(String.class)
                .value(body -> {
                    try {
                        String display = new ObjectMapper().readTree(body)
                                .path("event").path("actor").path("displaySnapshot").asText();
                        assertThat(display).isEqualTo("<script>alert(1)</script>\r\nX-Forged: yes");
                        assertThat(body).doesNotContain("\r", "\n");
                    } catch (Exception exception) {
                        throw new AssertionError(exception);
                    }
                });
    }

    private void assertIncomplete(Fixture fixture) {
        fixture.client().get().uri("/api/v1/audit/events" + WINDOW)
                .exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().valueMatches(HttpHeaders.CACHE_CONTROL, ".*no-store.*")
                .expectBody(String.class)
                .value(body -> {
                    assertThat(body).contains("AUDIT_SOURCE_INCOMPLETE");
                    assertThat(body).doesNotContain("postgres", "password", "timed out");
                });
    }

    private Fixture fixture(
            MatrixRepository repository,
            PermissionDecisionService permissions,
            AuditQueryRateLimiter limiter,
            Duration queryTimeout
    ) {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        AuditFieldPolicy fieldPolicy = new AuditFieldPolicy();
        AuditQueryService queries = new AuditQueryService(
                repository,
                new AuditCursorCodec(
                        mapper,
                        "audit-api-security-matrix-secret-at-least-32-bytes",
                        Duration.ofMinutes(15),
                        clock
                ),
                fieldPolicy,
                clock,
                queryTimeout
        );
        SecurityContextAccessor security = new SecurityContextAccessor("");
        AuditEventWriter writer = mock(AuditEventWriter.class);
        when(writer.append(any(), any())).thenReturn(Mono.empty());
        AuditSensitiveViewService sensitive = new AuditSensitiveViewService(
                repository, writer, new AuditTrustedContextResolver(security), fieldPolicy,
                queryTimeout, clock
        );
        AuditTargetReferenceProbe references = new AuditTargetReferenceProbe() {
            @Override
            public Mono<Boolean> agentOpsRunExists(UUID runId) {
                return Mono.just(false);
            }

            @Override
            public Mono<Boolean> trajectoryExists(UUID sessionId) {
                return Mono.just(false);
            }
        };
        AuditQueryController controller = new AuditQueryController(
                queries,
                new AuditScopeAuthorizer(security, permissions),
                permissions,
                sensitive,
                new AuditTargetDeepLinkService(permissions, references),
                new AuditRecentAuthenticationPolicy(Duration.ofMinutes(5), clock),
                limiter,
                true,
                false
        );
        return new Fixture(controller);
    }

    private PermissionDecisionService permissions() {
        PermissionDecisionService permissions = mock(PermissionDecisionService.class);
        when(permissions.can(any())).thenReturn(Mono.just(false));
        return permissions;
    }

    private PermissionDecisionService allowedPermissions() {
        PermissionDecisionService permissions = permissions();
        when(permissions.requireAdminControlPlane(any())).thenReturn(Mono.empty());
        return permissions;
    }

    private PermissionDecisionService deniedViewPermissions() {
        PermissionDecisionService permissions = permissions();
        when(permissions.requireAdminControlPlane(IamPermissionCatalog.AUDIT_VIEW))
                .thenReturn(Mono.error(new AccessDeniedException("denied")));
        return permissions;
    }

    private AuditQueryRateLimiter limiter(boolean enabled) {
        return new AuditQueryRateLimiter(
                enabled, 100, 10, Duration.ofMinutes(1), 100,
                Clock.fixed(NOW, ZoneOffset.UTC)
        );
    }

    private static AuditQueryEvent event(String actorDisplay) {
        return new AuditQueryEvent(
                UUID.randomUUID(), "auth.login.failed", (short) 1, "SECURITY_ACCESS",
                NOW.minusSeconds(5), NOW.minusSeconds(5), NOW.minusSeconds(5),
                "test", "failed", "FAILURE", "WARNING", "audit.auth.login.failed",
                "INVALID_CREDENTIALS", null,
                "HUMAN", "masked:user", actorDisplay,
                null, null, null, null, null, null,
                null, null, null,
                null, null, "INSTANCE", null,
                "request-1", "correlation-1", null, null,
                null, null, null, null, null, null, null,
                "auth", "login_attempt", UUID.randomUUID().toString(), 0, "NATIVE",
                "INTERNAL", "NOT_REQUIRED", "SECURITY_ACCESS",
                JsonNodeFactory.instance.arrayNode(),
                JsonNodeFactory.instance.objectNode().put("safe", "value")
        );
    }

    private record Fixture(AuditQueryController controller) {
        WebTestClient client() {
            return client(ADMIN);
        }

        WebTestClient client(RequestIdentity identity) {
            return WebTestClient.bindToController(controller)
                    .controllerAdvice(new AuditApiExceptionHandler())
                    .webFilter((exchange, chain) -> chain.filter(exchange)
                            .contextWrite(context -> context.put(RequestIdentity.CONTEXT_KEY, identity)))
                    .build();
        }
    }

    private record Call(String operation, AuditAuthorizedScope scope) {
    }

    private static final class MatrixRepository implements AuditQueryRepository {
        private final List<Call> calls = new ArrayList<>();
        private final List<PageRequest> pageRequests = new ArrayList<>();
        private AuditQueryEvent event = event("Masked admin");
        private boolean detailVisible = true;
        private Mono<List<AuditQueryEvent>> page = Mono.just(List.of());

        @Override
        public Mono<List<AuditQueryEvent>> findPage(PageRequest request, AuditAuthorizedScope scope) {
            calls.add(new Call("list", scope));
            pageRequests.add(request);
            return page;
        }

        @Override
        public Mono<AuditQueryEvent> findById(UUID eventId, AuditAuthorizedScope scope) {
            calls.add(new Call("detail", scope));
            return detailVisible && event.eventId().equals(eventId) ? Mono.just(event) : Mono.empty();
        }

        @Override
        public Mono<List<AuditRelatedEvent>> findRelated(
                UUID eventId,
                int limit,
                AuditAuthorizedScope scope
        ) {
            calls.add(new Call("related", scope));
            return Mono.just(List.of());
        }

        @Override
        public Mono<List<AuditFacetCount>> facets(AuditQueryFilter filter, AuditAuthorizedScope scope) {
            calls.add(new Call("facets", scope));
            return Mono.just(List.of());
        }

        @Override
        public Mono<AuditSummary> summary(AuditQueryFilter filter, AuditAuthorizedScope scope) {
            calls.add(new Call("summary", scope));
            return Mono.just(new AuditSummary(0, 0, 0, 0, 0, 0));
        }

        @Override
        public Mono<Instant> newestRecordedAfter(
                AuditQueryFilter filter,
                Instant sinceSnapshot,
                Instant checkedAt,
                AuditAuthorizedScope scope
        ) {
            calls.add(new Call("newest", scope));
            return Mono.empty();
        }

        @Override
        public Mono<Instant> latestRecordedAt(AuditAuthorizedScope scope) {
            calls.add(new Call("health", scope));
            return Mono.empty();
        }
    }
}
