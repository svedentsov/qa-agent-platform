package com.svedentsov.qa.audit.api;

import com.svedentsov.qa.audit.application.AuditEventFactory;
import com.svedentsov.qa.audit.application.AuditEventStore;
import com.svedentsov.qa.audit.application.AuditIngestionMetrics;
import com.svedentsov.qa.audit.application.AuditQueryMetrics;
import com.svedentsov.qa.audit.application.AuditQueryService;
import com.svedentsov.qa.audit.application.AuditRuntimeSourceReceiptOwnershipValidator;
import com.svedentsov.qa.audit.application.AuditSensitiveViewService;
import com.svedentsov.qa.audit.application.AuditSourceHealthService;
import com.svedentsov.qa.audit.application.AuditTrustedContextResolver;
import com.svedentsov.qa.audit.application.DefaultAuditEventWriter;
import com.svedentsov.qa.audit.application.DefaultAuditOutboxWriter;
import com.svedentsov.qa.audit.config.AuditQueryDatabaseConfiguration;
import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditCorrelation;
import com.svedentsov.qa.audit.domain.AuditEventDraft;
import com.svedentsov.qa.audit.domain.AuditEventEnvelope;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.domain.AuditPrincipal;
import com.svedentsov.qa.audit.domain.AuditProvenance;
import com.svedentsov.qa.audit.domain.AuditResourceScope;
import com.svedentsov.qa.audit.domain.AuditSource;
import com.svedentsov.qa.audit.domain.AuditTarget;
import com.svedentsov.qa.audit.domain.TrustedAuditContext;
import com.svedentsov.qa.audit.infrastructure.AuditOutboxRepository;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditEventStore;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditRuntimeSourceReceiptWriter;
import com.svedentsov.qa.audit.infrastructure.PostgresAuditTargetReferenceProbe;
import com.svedentsov.qa.audit.query.AuditCursorCodec;
import com.svedentsov.qa.audit.security.AuditFieldPolicy;
import com.svedentsov.qa.audit.security.AuditQueryRateLimiter;
import com.svedentsov.qa.audit.security.AuditRecentAuthenticationPolicy;
import com.svedentsov.qa.audit.security.AuditScopeAuthorizer;
import com.svedentsov.qa.iam.config.IamSecurityProperties;
import com.svedentsov.qa.iam.domain.EffectivePermissionResolver;
import com.svedentsov.qa.iam.domain.IamAccountType;
import com.svedentsov.qa.iam.domain.IamIdentitySource;
import com.svedentsov.qa.iam.domain.IamPermissionCatalog;
import com.svedentsov.qa.iam.domain.IamUserStatus;
import com.svedentsov.qa.iam.infrastructure.IamIdentityRepository;
import com.svedentsov.qa.iam.security.DefaultAuthorizationDeniedCanonicalAuditProducer;
import com.svedentsov.qa.iam.security.IamSecurityMetrics;
import com.svedentsov.qa.iam.security.IamUserPrincipal;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.shared.security.CsrfTokenCookieWebFilter;
import com.svedentsov.qa.shared.security.RequestIdentityWebFilter;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import com.svedentsov.qa.shared.security.SessionIdentitySecurityConfiguration;
import com.svedentsov.qa.shared.security.auth.AuthController;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.r2dbc.spi.ConnectionFactories;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real-network acceptance boundary for Audit: Reactor Netty, the production session/CSRF
 * security chain, production controllers/services/repositories and PostgreSQL are all used.
 *
 * <p>The test intentionally does not claim browser/Playwright or trusted reverse-proxy coverage.
 * Those deployment boundaries require their own environment-owned acceptance evidence.</p>
 */
@SpringBootTest(
        classes = AuditFullStackHttpPostgresTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.main.web-application-type=reactive",
                "spring.flyway.enabled=false",
                "spring.ai.model.chat=none",
                "spring.ai.model.embedding=none",
                "app.security.identity.jwt.enabled=false",
                "app.security.identity.fixed-principal-enabled=false",
                "app.security.auth.login-throttle.enabled=false",
                "app.security.iam.recent-authentication-window=PT5M",
                "app.audit.environment=http-e2e",
                "app.audit.ui.enabled=true",
                "app.audit.export.enabled=false",
                "APP_AUDIT_CURSOR_HMAC_SECRET=http-e2e-cursor-secret-at-least-32-bytes-long",
                "APP_AUDIT_QUERY_TIMEOUT=PT5S",
                "APP_AUDIT_QUERY_RATE_LIMIT_ENABLED=false"
        }
)
@ContextConfiguration(initializers = AuditFullStackHttpPostgresTest.PostgresInitializer.class)
class AuditFullStackHttpPostgresTest {

    private static final String QUERY_PASSWORD = "audit-query-http-test-password";
    private static final String ADMIN_USERNAME = "audit.admin@example.test";
    private static final String USER_USERNAME = "audit.user@example.test";
    private static final String PASSWORD = "correct horse battery staple";
    private static final UUID ADMIN_ID = UUID.fromString("76000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("76000000-0000-0000-0000-000000000002");
    private static final AtomicBoolean ADMIN_AUTHENTICATION_IS_RECENT = new AtomicBoolean(true);
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_http")
            .withUsername("qa")
            .withPassword("qa");

    @LocalServerPort
    private int port;

    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;
    private final DatabaseClient runtimeDatabase;

    private WebTestClient client;

    @Autowired
    AuditFullStackHttpPostgresTest(
            AuditEventFactory eventFactory,
            AuditEventStore eventStore,
            DatabaseClient runtimeDatabase
    ) {
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
        this.runtimeDatabase = runtimeDatabase;
    }

    @BeforeEach
    void createRealNetworkClient() {
        ADMIN_AUTHENTICATION_IS_RECENT.set(true);
        assertThat(port).isPositive();
        client = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(15))
                .build();
    }

    @AfterAll
    static void stopPostgres() {
        POSTGRES.stop();
    }

    @Test
    void realHttpSessionAndDedicatedQueryPrincipalCoverTheCompleteReadSurface() {
        Seed seed = seedRelatedEvents("read-surface");
        Session session = login(ADMIN_USERNAME);

        EntityExchangeResult<AuditApiDtos.EventPage> list = client.get()
                .uri(builder -> builder.path("/api/v1/audit/events")
                        .queryParam("from", seed.from())
                        .queryParam("to", seed.to())
                        .queryParam("actorId", seed.actorId())
                        .queryParam("limit", "10")
                        .build())
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL,
                        value -> assertThat(value).contains("no-store"))
                .expectBody(AuditApiDtos.EventPage.class)
                .returnResult();
        assertThat(list.getResponseBody()).isNotNull();
        assertThat(list.getResponseBody().items())
                .extracting(AuditApiDtos.EventListItem::eventId)
                .containsExactly(seed.caused().eventId(), seed.anchor().eventId());
        assertThat(list.getResponseBody().sourceHealth())
                .extracting(AuditApiDtos.SourceHealth::source)
                .contains("canonical-audit-store", "producer-runtime-completeness");

        client.get()
                .uri("/api/v1/audit/events/{eventId}", seed.anchor().eventId())
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL,
                        value -> assertThat(value).contains("no-store"))
                .expectBody()
                .jsonPath("$.event.eventId").isEqualTo(seed.anchor().eventId().toString())
                .jsonPath("$.restrictedFieldsOmitted").isEqualTo(true)
                .jsonPath("$.changes").doesNotExist()
                .jsonPath("$.metadata").doesNotExist();

        EntityExchangeResult<AuditApiDtos.RelatedEvents> related = client.get()
                .uri("/api/v1/audit/events/{eventId}/related?limit=10", seed.anchor().eventId())
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuditApiDtos.RelatedEvents.class)
                .returnResult();
        assertThat(related.getResponseBody()).isNotNull();
        assertThat(related.getResponseBody().items()).anySatisfy(item -> {
            assertThat(item.event().eventId()).isEqualTo(seed.caused().eventId());
            assertThat(item.relation()).isEqualTo("CAUSED_BY");
        });

        EntityExchangeResult<AuditApiDtos.Facets> facets = client.get()
                .uri(builder -> builder.path("/api/v1/audit/facets")
                        .queryParam("from", seed.from())
                        .queryParam("to", seed.to())
                        .queryParam("actorId", seed.actorId())
                        .build())
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuditApiDtos.Facets.class)
                .returnResult();
        assertThat(facets.getResponseBody()).isNotNull();
        assertThat(facets.getResponseBody().outcomes()).contains(
                new AuditApiDtos.FacetValue("FAILURE", 2)
        );

        EntityExchangeResult<AuditApiDtos.Summary> summary = client.get()
                .uri(builder -> builder.path("/api/v1/audit/summary")
                        .queryParam("from", seed.from())
                        .queryParam("to", seed.to())
                        .queryParam("actorId", seed.actorId())
                        .build())
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectBody(AuditApiDtos.Summary.class)
                .returnResult();
        assertThat(summary.getResponseBody()).isNotNull();
        assertThat(summary.getResponseBody().total()).isEqualTo(2);
        assertThat(summary.getResponseBody().failures()).isEqualTo(2);

        client.get()
                .uri(builder -> builder.path("/api/v1/audit/events/new")
                        .queryParam("sinceSnapshot", seed.from())
                        .queryParam("from", seed.from())
                        .queryParam("to", seed.to())
                        .queryParam("actorId", seed.actorId())
                        .build())
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.hasNewEvents").isEqualTo(true);

        EntityExchangeResult<List<AuditApiDtos.EventType>> eventTypes = client.get()
                .uri("/api/v1/audit/event-types")
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectBodyList(AuditApiDtos.EventType.class)
                .returnResult();
        assertThat(eventTypes.getResponseBody())
                .extracting(AuditApiDtos.EventType::eventType)
                .contains("auth.login.failed", "audit.event.sensitive_viewed");

        client.get()
                .uri("/api/v1/audit/capabilities")
                .cookie(session.session().getName(), session.session().getValue())
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL,
                        value -> assertThat(value).contains("no-store"))
                .expectBody()
                .jsonPath("$.uiEnabled").isEqualTo(true)
                .jsonPath("$.view").isEqualTo(true)
                .jsonPath("$.viewSensitive").isEqualTo(true)
                .jsonPath("$.export").isEqualTo(false)
                .jsonPath("$.instanceScopeOnly").isEqualTo(true);

        DatabaseClient queryPrincipal = DatabaseClient.create(ConnectionFactories.get(queryR2dbcUrl()));
        StepVerifier.create(queryPrincipal.sql("DELETE FROM audit_events").fetch().rowsUpdated())
                .expectErrorSatisfies(error -> assertThat(errorMessages(error))
                        .containsIgnoringCase("permission denied"))
                .verify();
    }

    @Test
    void realSecurityChainRejectsAnonymousAndNonAdminHeaderSpoofingBeforeQueryAccess() {
        Seed seed = seedRelatedEvents("authorization");

        client.get()
                .uri("/api/v1/audit/events")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL,
                        value -> assertThat(value).contains("no-store"))
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUTHENTICATION_REQUIRED");

        Session user = login(USER_USERNAME);
        client.get()
                .uri(builder -> builder.path("/api/v1/audit/events")
                        .queryParam("from", seed.from())
                        .queryParam("to", seed.to())
                        .queryParam("actorId", seed.actorId())
                        .build())
                .cookie(user.session().getName(), user.session().getValue())
                .header("X-User-Id", ADMIN_ID.toString())
                .header("X-User-Roles", "ROLE_ADMIN")
                .header("X-User-Permissions", IamPermissionCatalog.AUDIT_VIEW)
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL,
                        value -> assertThat(value).contains("no-store"))
                .expectBody()
                .jsonPath("$.code").isEqualTo("AUDIT_ACCESS_DENIED");

        Long denialOutboxRows = runtimeDatabase.sql("""
                        SELECT count(*) AS value
                          FROM audit_event_outbox
                         WHERE event_type = 'authorization.request.denied'
                        """)
                .map((row, metadata) -> row.get("value", Long.class))
                .one()
                .block();
        assertThat(denialOutboxRows).isNotNull().isPositive();
    }

    @Test
    void sensitiveViewRequiresCsrfAndRecentRealReauthenticationAndUsesServerIdentity() {
        Seed seed = seedRelatedEvents("sensitive");
        ADMIN_AUTHENTICATION_IS_RECENT.set(false);
        Session stale = login(ADMIN_USERNAME);

        client.post()
                .uri("/api/v1/audit/events/{eventId}/sensitive-view", seed.anchor().eventId())
                .cookie(stale.session().getName(), stale.session().getValue())
                .exchange()
                .expectStatus().isForbidden()
                .expectBody()
                .jsonPath("$.code").isEqualTo("ACCESS_DENIED");

        client.post()
                .uri("/api/v1/audit/events/{eventId}/sensitive-view", seed.anchor().eventId())
                .cookie(stale.session().getName(), stale.session().getValue())
                .cookie(stale.csrf().getName(), stale.csrf().getValue())
                .header("X-XSRF-TOKEN", stale.csrf().getValue())
                .exchange()
                .expectStatus().isForbidden()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL,
                        value -> assertThat(value).contains("no-store"))
                .expectBody()
                .jsonPath("$.code").isEqualTo("RECENT_AUTH_REQUIRED");

        ADMIN_AUTHENTICATION_IS_RECENT.set(true);
        EntityExchangeResult<Map> reauthentication = client.post()
                .uri("/api/v1/auth/reauthenticate")
                .cookie(stale.session().getName(), stale.session().getValue())
                .cookie(stale.csrf().getName(), stale.csrf().getValue())
                .header("X-XSRF-TOKEN", stale.csrf().getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectCookie().exists("QA_AGENT_SESSION")
                .expectBody(Map.class)
                .returnResult();
        ResponseCookie refreshedSession = requiredCookie(reauthentication, "QA_AGENT_SESSION");

        EntityExchangeResult<AuditApiDtos.EventDetail> revealed = client.post()
                .uri("/api/v1/audit/events/{eventId}/sensitive-view", seed.anchor().eventId())
                .cookie(refreshedSession.getName(), refreshedSession.getValue())
                .cookie(stale.csrf().getName(), stale.csrf().getValue())
                .header("X-XSRF-TOKEN", stale.csrf().getValue())
                .header("X-User-Id", "attacker-controlled-id")
                .header("X-User-Roles", "ROLE_USER")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().value(HttpHeaders.CACHE_CONTROL,
                        value -> assertThat(value).contains("no-store"))
                .expectBody(AuditApiDtos.EventDetail.class)
                .returnResult();
        assertThat(revealed.getResponseBody()).isNotNull();
        assertThat(revealed.getResponseBody().restrictedFieldsOmitted()).isFalse();
        assertThat(revealed.getResponseBody().metadata().path("failureCode").asText())
                .isEqualTo("HTTP_E2E_ANCHOR");

        String actorId = runtimeDatabase.sql("""
                        SELECT actor_id
                          FROM audit_events
                         WHERE event_type = 'audit.event.sensitive_viewed'
                           AND target_id = :targetId
                         ORDER BY recorded_at DESC, event_id DESC
                         LIMIT 1
                        """)
                .bind("targetId", seed.anchor().eventId().toString())
                .map((row, metadata) -> row.get("actor_id", String.class))
                .one()
                .block();
        assertThat(actorId).isEqualTo(ADMIN_ID.toString());
    }

    private Session login(String username) {
        EntityExchangeResult<Map> bootstrap = client.get()
                .uri("/api/v1/auth/me")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectCookie().exists("XSRF-TOKEN")
                .expectBody(Map.class)
                .returnResult();
        ResponseCookie csrf = requiredCookie(bootstrap, "XSRF-TOKEN");

        EntityExchangeResult<Map> login = client.post()
                .uri("/api/v1/auth/login")
                .cookie(csrf.getName(), csrf.getValue())
                .header("X-XSRF-TOKEN", csrf.getValue())
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("username", username, "password", PASSWORD))
                .exchange()
                .expectStatus().isOk()
                .expectCookie().exists("QA_AGENT_SESSION")
                .expectBody(Map.class)
                .returnResult();
        return new Session(requiredCookie(login, "QA_AGENT_SESSION"), csrf);
    }

    private ResponseCookie requiredCookie(EntityExchangeResult<?> result, String name) {
        ResponseCookie cookie = result.getResponseCookies().getFirst(name);
        assertThat(cookie).as("response cookie %s", name).isNotNull();
        return cookie;
    }

    private Seed seedRelatedEvents(String label) {
        String actorId = "http-e2e-" + label + '-' + UUID.randomUUID();
        Instant base = Instant.now().minusSeconds(30);
        UUID runId = UUID.randomUUID();
        AuditEventEnvelope anchor = append(
                label + "-anchor-" + UUID.randomUUID(), actorId, base.plusSeconds(1),
                "HTTP_E2E_ANCHOR", runId, null
        );
        AuditEventEnvelope caused = append(
                label + "-caused-" + UUID.randomUUID(), actorId, base.plusSeconds(2),
                "HTTP_E2E_CAUSED", runId, anchor.eventId()
        );
        return new Seed(
                actorId,
                base.minusSeconds(5).toString(),
                Instant.now().plusSeconds(30).toString(),
                anchor,
                caused
        );
    }

    private AuditEventEnvelope append(
            String sourceId,
            String actorId,
            Instant occurredAt,
            String failureCode,
            UUID runId,
            UUID causationEventId
    ) {
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed",
                (short) 1,
                occurredAt,
                AuditOutcome.FAILURE,
                failureCode,
                null,
                new AuditTarget("USER_LOGIN", "masked:" + actorId, null),
                new AuditSource("auth", "login_attempt", sourceId, 0, AuditProvenance.NATIVE),
                List.of(),
                Map.of("failureCode", failureCode, "authMethod", "session")
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, actorId, "Masked HTTP E2E user"),
                null,
                null,
                null,
                "authenticated",
                null,
                null,
                null,
                AuditResourceScope.instance(),
                new AuditCorrelation(
                        "request-" + sourceId,
                        "correlation-" + sourceId,
                        causationEventId,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        runId,
                        null,
                        null,
                        null,
                        null
                )
        );
        AuditEventEnvelope event = eventFactory.materialize(draft, context);
        eventStore.append(event).block(Duration.ofSeconds(5));
        return event;
    }

    private static String queryR2dbcUrl() {
        return "r2dbc:postgresql://%s:%s@%s:%d/%s".formatted(
                "qa_audit_query",
                QUERY_PASSWORD,
                POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                POSTGRES.getDatabaseName()
        );
    }

    private static String runtimeR2dbcUrl() {
        return "r2dbc:postgresql://%s:%d/%s".formatted(
                POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                POSTGRES.getDatabaseName()
        );
    }

    private static String errorMessages(Throwable error) {
        StringBuilder messages = new StringBuilder();
        Throwable current = error;
        while (current != null) {
            if (current.getMessage() != null) {
                messages.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
        }
        return messages.toString();
    }

    private record Session(ResponseCookie session, ResponseCookie csrf) {
    }

    private record Seed(
            String actorId,
            String from,
            String to,
            AuditEventEnvelope anchor,
            AuditEventEnvelope caused
    ) {
    }

    static final class PostgresInitializer
            implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        private static final AtomicBoolean PREPARED = new AtomicBoolean();

        @Override
        public void initialize(ConfigurableApplicationContext context) {
            prepareDatabase();
            ConfigurableEnvironment environment = context.getEnvironment();
            TestPropertySourceUtils.addInlinedPropertiesToEnvironment(
                    environment,
                    "spring.r2dbc.url=" + runtimeR2dbcUrl(),
                    "spring.r2dbc.username=" + POSTGRES.getUsername(),
                    "spring.r2dbc.password=" + POSTGRES.getPassword(),
                    "app.audit.query.database.url=" + runtimeR2dbcUrl(),
                    "app.audit.query.database.username=qa_audit_query",
                    "app.audit.query.database.password=" + QUERY_PASSWORD
            );
        }

        private static void prepareDatabase() {
            if (!PREPARED.compareAndSet(false, true)) {
                return;
            }
            POSTGRES.start();
            try (Connection connection = POSTGRES.createConnection("");
                 Statement statement = connection.createStatement()) {
                statement.execute("CREATE ROLE qa_runtime NOLOGIN");
                statement.execute("CREATE ROLE qa_audit_query LOGIN PASSWORD '" + QUERY_PASSWORD + "'");
                statement.execute("CREATE ROLE qa_audit_retention NOLOGIN");
                statement.execute("""
                        CREATE ROLE qa_audit_retention_operator LOGIN PASSWORD 'retention-http-test-password'
                        """);
                statement.execute("""
                        CREATE TABLE async_tasks (
                            id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
                            session_id UUID,
                            status VARCHAR(50) NOT NULL,
                            error_message TEXT,
                            created_at TIMESTAMPTZ NOT NULL,
                            updated_at TIMESTAMPTZ NOT NULL
                        )
                        """);
                createSchedulerSourceTables(statement);
            } catch (Exception exception) {
                throw new IllegalStateException("Unable to prepare Audit HTTP PostgreSQL", exception);
            }
            Flyway flyway = Flyway.configure()
                    .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                    .baselineVersion("410")
                    .target("430")
                    .load();
            flyway.baseline();
            flyway.migrate();
            flyway.validate();
        }
    }

    @SpringBootConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration(excludeName = {
            "org.springframework.boot.autoconfigure.data.neo4j.Neo4jDataAutoConfiguration",
            "org.springframework.boot.autoconfigure.data.neo4j.Neo4jReactiveDataAutoConfiguration",
            "org.springframework.boot.autoconfigure.data.neo4j.Neo4jRepositoriesAutoConfiguration",
            "org.springframework.boot.autoconfigure.data.neo4j.Neo4jReactiveRepositoriesAutoConfiguration",
            "org.springframework.boot.autoconfigure.neo4j.Neo4jAutoConfiguration",
            "org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
            "org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
            "org.springframework.ai.vectorstore.pgvector.autoconfigure.PgVectorStoreAutoConfiguration"
    })
    @EnableConfigurationProperties(IamSecurityProperties.class)
    @ComponentScan(
            basePackageClasses = AuthController.class,
            useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.svedentsov\\.qa\\.shared\\.security\\.auth\\.(AuthController|AuthExceptionHandler|AuthAuditLogger|LoginAttemptLimiter|DefaultAuthCanonicalAuditProducer|SecurityJsonResponseWriter|ApiAwareAuthenticationEntryPoint|JsonAccessDeniedHandler)"
            )
    )
    @Import({
            SessionIdentitySecurityConfiguration.class,
            CsrfTokenCookieWebFilter.class,
            RequestIdentityWebFilter.class,
            SecurityContextAccessor.class,
            PermissionDecisionService.class,
            IamSecurityMetrics.class,
            EffectivePermissionResolver.class,
            IamIdentityRepository.class,
            DefaultAuthorizationDeniedCanonicalAuditProducer.class,
            AuditQueryController.class,
            AuditApiExceptionHandler.class,
            AuditTargetDeepLinkService.class,
            PostgresAuditTargetReferenceProbe.class,
            AuditQueryDatabaseConfiguration.class,
            AuditQueryService.class,
            AuditSensitiveViewService.class,
            AuditSourceHealthService.class,
            AuditTrustedContextResolver.class,
            AuditEventFactory.class,
            AuditIngestionMetrics.class,
            AuditQueryMetrics.class,
            AuditCursorCodec.class,
            AuditFieldPolicy.class,
            AuditQueryRateLimiter.class,
            AuditRecentAuthenticationPolicy.class,
            AuditScopeAuthorizer.class,
            AuditRuntimeSourceReceiptOwnershipValidator.class,
            PostgresAuditEventStore.class,
            PostgresAuditRuntimeSourceReceiptWriter.class,
            AuditOutboxRepository.class,
            DefaultAuditEventWriter.class,
            DefaultAuditOutboxWriter.class
    })
    static class TestApplication {

        @Bean
        ReactiveUserDetailsService auditHttpUsers() {
            return username -> {
                if (ADMIN_USERNAME.equalsIgnoreCase(username)) {
                    Instant authenticatedAt = ADMIN_AUTHENTICATION_IS_RECENT.get()
                            ? Instant.now()
                            : Instant.now().minus(Duration.ofMinutes(10));
                    return Mono.just(principal(
                            ADMIN_ID,
                            ADMIN_USERNAME,
                            List.of("ROLE_ADMIN"),
                            IamPermissionCatalog.humanAdminWildcard(),
                            authenticatedAt
                    ));
                }
                if (USER_USERNAME.equalsIgnoreCase(username)) {
                    return Mono.just(principal(
                            USER_ID,
                            USER_USERNAME,
                            List.of("ROLE_USER"),
                            IamPermissionCatalog.defaultUserPermissions(),
                            Instant.now()
                    ));
                }
                return Mono.empty();
            };
        }

        @Bean
        MeterRegistry auditHttpMeterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        Clock auditHttpClock() {
            return Clock.systemUTC();
        }

        private static IamUserPrincipal principal(
                UUID id,
                String username,
                List<String> roles,
                Set<String> permissions,
                Instant authenticatedAt
        ) {
            List<GrantedAuthority> authorities = java.util.stream.Stream.concat(
                            roles.stream(), permissions.stream())
                    .map(SimpleGrantedAuthority::new)
                    .map(GrantedAuthority.class::cast)
                    .toList();
            return new IamUserPrincipal(
                    id,
                    IamAccountType.HUMAN,
                    IamIdentitySource.LOCAL,
                    username,
                    username,
                    username,
                    "{noop}" + PASSWORD,
                    IamUserStatus.ACTIVE,
                    true,
                    false,
                    null,
                    null,
                    "audit-http-e2e",
                    authenticatedAt,
                    authenticatedAt,
                    roles,
                    permissions,
                    authorities
            );
        }
    }
}
