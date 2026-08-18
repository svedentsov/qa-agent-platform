package com.svedentsov.qa.audit.browser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Download;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.Request;
import com.microsoft.playwright.Response;
import com.microsoft.playwright.options.ServiceWorkerPolicy;
import com.microsoft.playwright.options.WaitUntilState;
import com.svedentsov.qa.audit.api.AuditApiExceptionHandler;
import com.svedentsov.qa.audit.api.AuditQueryController;
import com.svedentsov.qa.audit.api.AuditTargetDeepLinkService;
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
import com.svedentsov.qa.audit.export.AuditExportAuditTrail;
import com.svedentsov.qa.audit.export.AuditExportController;
import com.svedentsov.qa.audit.export.AuditExportExceptionHandler;
import com.svedentsov.qa.audit.export.AuditExportMetrics;
import com.svedentsov.qa.audit.export.AuditExportProcessor;
import com.svedentsov.qa.audit.export.AuditExportProperties;
import com.svedentsov.qa.audit.export.AuditExportRowSource;
import com.svedentsov.qa.audit.export.AuditExportSerializer;
import com.svedentsov.qa.audit.export.AuditExportService;
import com.svedentsov.qa.audit.export.AuditExportUnitOfWork;
import com.svedentsov.qa.audit.export.EncryptedFilesystemAuditExportArtifactStore;
import com.svedentsov.qa.audit.export.PostgresAuditExportJobRepository;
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
import com.svedentsov.qa.web.api.controller.WebUIController;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.support.DefaultSingletonBeanRegistry;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.ReactiveUserDetailsService;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.support.TestPropertySourceUtils;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.audit.testing.AuditPostgresBaseline410Fixture.createSchedulerSourceTables;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real browser acceptance boundary for Audit. No Playwright route/request interception is used:
 * Chromium talks to the Reactor Netty server, which uses the production session/CSRF chain,
 * production Audit controllers/services/repositories and a real PostgreSQL container.
 *
 * <p>Trusted reverse-proxy header sanitization remains a deployment/stage boundary.</p>
 */
@SpringBootTest(
        classes = AuditBrowserFullStackPostgresTest.TestApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
        properties = {
                "server.address=localhost",
                "server.port=8080",
                "spring.main.web-application-type=reactive",
                "spring.flyway.enabled=false",
                "spring.ai.model.chat=none",
                "spring.ai.model.embedding=none",
                "app.security.identity.jwt.enabled=false",
                "app.security.identity.fixed-principal-enabled=false",
                "app.security.auth.login-throttle.enabled=false",
                "app.security.iam.recent-authentication-window=PT5M",
                "app.audit.environment=browser-e2e",
                "app.audit.ui.enabled=true",
                "app.audit.export.enabled=true",
                "app.audit.export.max-rows=1000",
                "app.audit.export.max-bytes=1048576",
                "app.audit.export.page-size=20",
                "app.audit.export.artifact-ttl=PT5M",
                "app.audit.export.worker-lease=PT1M",
                "APP_AUDIT_CURSOR_HMAC_SECRET=browser-e2e-cursor-secret-at-least-32-bytes-long",
                "APP_AUDIT_QUERY_TIMEOUT=PT5S",
                "APP_AUDIT_QUERY_RATE_LIMIT_ENABLED=false"
        }
)
@ContextConfiguration(initializers = AuditBrowserFullStackPostgresTest.PostgresInitializer.class)
@ExtendWith(OutputCaptureExtension.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AuditBrowserFullStackPostgresTest {

    private static final String TARGET_BASE_URL = ExclusiveLocalhost8080TestLease.TARGET_BASE_URL;
    private static final String QUERY_PASSWORD = "audit-query-browser-test-password";
    private static final String ADMIN_USERNAME = "audit.browser.admin@example.test";
    private static final String PASSWORD = "correct horse battery staple";
    private static final UUID ADMIN_ID = UUID.fromString("78000000-0000-0000-0000-000000000001");
    private static final AtomicBoolean AUTHENTICATION_IS_RECENT = new AtomicBoolean(false);
    private static final AtomicReference<ExclusiveLocalhost8080TestLease> SERVER_LEASE =
            new AtomicReference<>();
    private static final Path BUILD_ROOT = Path.of("build").toAbsolutePath().normalize();
    private static final Path EXPORT_ROOT = BUILD_ROOT
            .resolve("test-runtime-artifacts/audit-browser-export-" + UUID.randomUUID())
            .normalize();
    private static final String EXPORT_KEY = Base64.getEncoder().encodeToString(new byte[32]);
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("qa_agent_platform_audit_browser")
            .withUsername("qa")
            .withPassword("qa");

    @LocalServerPort
    private int port;

    private final AuditEventFactory eventFactory;
    private final AuditEventStore eventStore;
    private final AuditExportProcessor exportProcessor;
    private final DatabaseClient runtimeDatabase;
    private final MeterRegistry meterRegistry;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    @Autowired
    AuditBrowserFullStackPostgresTest(
            AuditEventFactory eventFactory,
            AuditEventStore eventStore,
            AuditExportProcessor exportProcessor,
            DatabaseClient runtimeDatabase,
            MeterRegistry meterRegistry,
            ObjectMapper objectMapper,
            Environment environment
    ) {
        this.eventFactory = eventFactory;
        this.eventStore = eventStore;
        this.exportProcessor = exportProcessor;
        this.runtimeDatabase = runtimeDatabase;
        this.meterRegistry = meterRegistry;
        this.objectMapper = objectMapper;
        this.environment = environment;
    }

    @BeforeEach
    void requireStaleLoginAndEmptyArtifactDirectory() throws Exception {
        AUTHENTICATION_IS_RECENT.set(false);
        Files.createDirectories(EXPORT_ROOT);
        assertThat(port).isEqualTo(8080);
        assertThat(environment.getProperty("server.address")).isEqualTo("localhost");
        assertThat(TARGET_BASE_URL).isEqualTo("http://localhost:8080");
    }

    @AfterAll
    static void stopPostgresAndRemoveEncryptedArtifacts() throws Exception {
        POSTGRES.stop();
        assertThat(EXPORT_ROOT.startsWith(BUILD_ROOT)).isTrue();
        if (Files.exists(EXPORT_ROOT)) {
            try (var paths = Files.walk(EXPORT_ROOT)) {
                paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (Exception exception) {
                        throw new IllegalStateException("Unable to remove Audit browser test artifact", exception);
                    }
                });
            }
        }
    }

    @Test
    @Timeout(value = 4, unit = TimeUnit.MINUTES)
    void realBrowserCoversLoginRestrictedRevealAndEncryptedExportWithoutForbiddenCorpus(
            CapturedOutput capturedOutput
    ) throws Exception {
        String forbiddenCorpus = "FORBIDDEN_BROWSER_SECRET_" + UUID.randomUUID();
        Seed seed = seedRedactedEvent(forbiddenCorpus);
        String baseUrl = TARGET_BASE_URL;
        assertThat(baseUrl).isEqualTo("http://localhost:8080");
        System.out.println("AUDIT_BROWSER_EVIDENCE_TARGET=http://localhost:8080");
        List<ObservedJsonResponse> jsonResponses = new CopyOnWriteArrayList<>();
        List<String> responseCaptureFailures = new CopyOnWriteArrayList<>();
        List<ObservedSecurityRequest> securityRequests = new CopyOnWriteArrayList<>();

        try (Playwright playwright = Playwright.create();
             Browser browser = playwright.chromium().launch(new BrowserType.LaunchOptions()
                     .setHeadless(true)
                     .setTimeout(60_000));
             BrowserContext context = browser.newContext(new Browser.NewContextOptions()
                     .setBaseURL(baseUrl)
                     .setAcceptDownloads(true)
                     .setServiceWorkers(ServiceWorkerPolicy.BLOCK))) {
            context.setDefaultTimeout(30_000);
            context.setDefaultNavigationTimeout(60_000);
            Page page = context.newPage();
            observeAuditJson(page, jsonResponses, responseCaptureFailures);
            observeSecurityRequests(page, securityRequests);

            Response shell = page.navigate("/audit", new Page.NavigateOptions()
                    .setWaitUntil(WaitUntilState.DOMCONTENTLOADED));
            assertThat(shell).isNotNull();
            assertThat(shell.status()).isEqualTo(200);
            assertExactTargetOrigin(shell.url());

            Locator username = page.locator("#auth-username");
            username.waitFor();
            URI loginUri = URI.create(page.url());
            assertExactTargetOrigin(loginUri.toString());
            assertThat(loginUri.getPath()).isEqualTo("/login");
            assertThat(queryParameter(loginUri, "returnTo")).isEqualTo("/audit");

            username.fill(ADMIN_USERNAME);
            page.locator("#auth-password").fill(PASSWORD);
            Response listResponse = page.waitForResponse(
                    response -> requestIs(response, "GET", "/api/v1/audit/events"),
                    () -> page.locator("form button[type=submit]").click()
            );
            assertThat(listResponse.status()).isEqualTo(200);
            assertExactTargetOrigin(listResponse.url());
            page.waitForURL(url -> URI.create(url).getPath().equals("/audit"));
            assertExactTargetOrigin(page.url());

            Locator eventRow = page.locator("tr[data-event-id='" + seed.event().eventId() + "']");
            eventRow.waitFor();
            assertThat(page.content()).doesNotContain(forbiddenCorpus);

            String detailPath = "/api/v1/audit/events/" + seed.event().eventId();
            Response redactedResponse = page.waitForResponse(
                    response -> requestIs(response, "GET", detailPath),
                    () -> eventRow.locator("button").click()
            );
            JsonNode redacted = objectMapper.readTree(redactedResponse.text());
            assertThat(redactedResponse.status()).isEqualTo(200);
            assertThat(redacted.path("restrictedFieldsOmitted").asBoolean()).isTrue();
            assertThat(redacted.has("metadata")).isFalse();
            assertThat(redacted.has("changes")).isFalse();
            assertThat(redactedResponse.text()).doesNotContain(forbiddenCorpus);
            page.locator("strong:text-is('Часть полей скрыта')").waitFor();
            assertThat(page.content()).contains("Часть полей скрыта").doesNotContain(forbiddenCorpus);

            page.locator("button:has-text('Показать чувствительные поля')").click();
            Locator reauthentication = page.locator("[role=dialog]:has(input[type=password])");
            reauthentication.waitFor();
            AUTHENTICATION_IS_RECENT.set(true);
            reauthentication.locator("input[type=password]").fill(PASSWORD);
            Response sensitiveResponse = page.waitForResponse(
                    response -> requestIs(response, "POST", detailPath + "/sensitive-view"),
                    () -> reauthentication.locator("button[type=submit]").click()
            );
            JsonNode sensitive = objectMapper.readTree(sensitiveResponse.text());
            assertThat(sensitiveResponse.status()).isEqualTo(200);
            assertThat(sensitive.path("restrictedFieldsOmitted").asBoolean()).isFalse();
            assertThat(sensitive.path("metadata").path("authMethod").asText()).isEqualTo("browser-e2e");
            assertThat(sensitive.path("metadata").path("failureCode").asText())
                    .doesNotContain(forbiddenCorpus);
            page.locator("dt:text-is('authMethod')").waitFor();
            assertThat(page.content()).contains("browser-e2e").doesNotContain(forbiddenCorpus);
            page.waitForCondition(() -> reauthentication.count() == 0);

            page.locator("button[aria-label='Закрыть детали']").click();
            page.waitForCondition(() -> page.locator("[role=dialog]").count() == 0);

            Locator createExport = page.locator("button:has-text('Подтвердить и создать экспорт')");
            createExport.waitFor();
            createExport.click();
            Locator exportReauthentication = page.locator("[role=dialog]:has(input[type=password])");
            exportReauthentication.waitFor();
            exportReauthentication.locator("input[type=password]").fill(PASSWORD);
            Response createResponse = page.waitForResponse(
                    response -> requestIs(response, "POST", "/api/v1/audit/exports"),
                    () -> exportReauthentication.locator("button[type=submit]").click()
            );
            assertThat(createResponse.status()).isEqualTo(202);
            JsonNode created = objectMapper.readTree(createResponse.text());
            UUID exportJobId = UUID.fromString(created.path("jobId").asText());

            Boolean processed = exportProcessor.processNext("audit-browser-e2e").block(Duration.ofSeconds(30));
            assertThat(processed).isTrue();
            Locator downloadExport = page.locator("button:has-text('Скачать один раз')");
            page.waitForCondition(downloadExport::isVisible,
                    new Page.WaitForConditionOptions().setTimeout(30_000));

            downloadExport.click();
            Locator downloadReauthentication = page.locator("[role=dialog]:has(input[type=password])");
            downloadReauthentication.waitFor();
            downloadReauthentication.locator("input[type=password]").fill(PASSWORD);
            Download download = page.waitForDownload(
                    () -> downloadReauthentication.locator("button[type=submit]").click()
            );
            String exportedCsv = Files.readString(download.path(), StandardCharsets.UTF_8);
            assertThat(exportedCsv)
                    .contains(seed.event().eventId().toString(), "auth.login.failed")
                    .doesNotContain(forbiddenCorpus);

            page.waitForCondition(
                    () -> page.content().contains("artifact отозван"),
                    new Page.WaitForConditionOptions().setTimeout(30_000)
            );
            assertThat(page.content()).doesNotContain(forbiddenCorpus);

            assertSensitiveTrailUsesServerActor(seed.event().eventId());
            assertExportTrailUsesServerActors(exportJobId);
            assertCanonicalPersistenceContainsNo(forbiddenCorpus);
            assertEveryObservedAuditJsonContainsNo(jsonResponses, responseCaptureFailures, forbiddenCorpus);
            assertCsrfAndReauthenticationOrder(securityRequests, exportJobId);
        }

        assertMetricsContainNo(forbiddenCorpus);
        assertThat(capturedOutput.getAll())
                .contains("AUDIT_BROWSER_EVIDENCE_TARGET=http://localhost:8080")
                .doesNotContain(forbiddenCorpus);
    }

    private Seed seedRedactedEvent(String forbiddenCorpus) {
        String sourceId = "browser-e2e-" + UUID.randomUUID();
        Instant occurredAt = Instant.now().minusSeconds(20);
        AuditEventDraft draft = new AuditEventDraft(
                "auth.login.failed",
                (short) 1,
                occurredAt,
                AuditOutcome.FAILURE,
                "BROWSER_E2E_FAILURE",
                null,
                new AuditTarget("USER_LOGIN", "masked:browser-e2e", "Masked browser login"),
                new AuditSource("auth", "login_attempt", sourceId, 0, AuditProvenance.NATIVE),
                List.of(),
                Map.of(
                        "failureCode", "authorization=Bearer " + forbiddenCorpus,
                        "authMethod", "browser-e2e"
                )
        );
        TrustedAuditContext context = new TrustedAuditContext(
                new AuditPrincipal(AuditActorType.HUMAN, "browser-seed-actor", "Browser seed actor"),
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
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                )
        );
        AuditEventEnvelope event = eventFactory.materialize(draft, context);
        assertThat(event.metadata().toString()).doesNotContain(forbiddenCorpus);
        eventStore.append(event).block(Duration.ofSeconds(5));
        return new Seed(event);
    }

    private void assertSensitiveTrailUsesServerActor(UUID eventId) {
        TrailRow trail = runtimeDatabase.sql("""
                        SELECT event_type, actor_type, actor_id, initiator_type, initiator_id
                          FROM audit_events
                         WHERE event_type = 'audit.event.sensitive_viewed'
                           AND target_id = :targetId
                         ORDER BY recorded_at DESC, event_id DESC
                         LIMIT 1
                        """)
                .bind("targetId", eventId.toString())
                .map((row, metadata) -> trailRow(row))
                .one()
                .block(Duration.ofSeconds(5));
        assertThat(trail).isEqualTo(new TrailRow(
                "audit.event.sensitive_viewed", "HUMAN", ADMIN_ID.toString(),
                "HUMAN", ADMIN_ID.toString()
        ));
    }

    private void assertExportTrailUsesServerActors(UUID jobId) {
        List<TrailRow> trail = runtimeDatabase.sql("""
                        SELECT event_type, actor_type, actor_id, initiator_type, initiator_id
                          FROM audit_events
                         WHERE target_type = 'AUDIT_EXPORT_JOB'
                           AND target_id = :targetId
                         ORDER BY source_sequence
                        """)
                .bind("targetId", jobId.toString())
                .map((row, metadata) -> trailRow(row))
                .all()
                .collectList()
                .block(Duration.ofSeconds(5));
        assertThat(trail).containsExactly(
                new TrailRow("audit.export.requested", "HUMAN", ADMIN_ID.toString(),
                        "HUMAN", ADMIN_ID.toString()),
                new TrailRow("audit.export.completed", "SYSTEM", "audit-export-worker",
                        "HUMAN", ADMIN_ID.toString()),
                new TrailRow("audit.export.downloaded", "HUMAN", ADMIN_ID.toString(),
                        "HUMAN", ADMIN_ID.toString())
        );
    }

    private TrailRow trailRow(io.r2dbc.spi.Row row) {
        return new TrailRow(
                row.get("event_type", String.class),
                row.get("actor_type", String.class),
                row.get("actor_id", String.class),
                row.get("initiator_type", String.class),
                row.get("initiator_id", String.class)
        );
    }

    private void assertCanonicalPersistenceContainsNo(String forbiddenCorpus) {
        Long rows = runtimeDatabase.sql("""
                        SELECT count(*) AS value
                          FROM audit_events event
                         WHERE row_to_json(event)::text LIKE ('%' || :forbidden || '%')
                        """)
                .bind("forbidden", forbiddenCorpus)
                .map((row, metadata) -> row.get("value", Long.class))
                .one()
                .block(Duration.ofSeconds(5));
        assertThat(rows).isZero();
    }

    private void assertEveryObservedAuditJsonContainsNo(
            List<ObservedJsonResponse> responses,
            List<String> captureFailures,
            String forbiddenCorpus
    ) {
        assertThat(captureFailures).isEmpty();
        assertThat(responses)
                .extracting(ObservedJsonResponse::path)
                .contains(
                        "/api/v1/audit/capabilities",
                        "/api/v1/audit/events",
                        "/api/v1/audit/exports"
                );
        assertThat(responses).allSatisfy(response ->
                assertThat(response.body()).doesNotContain(forbiddenCorpus));
        assertThat(responses).allSatisfy(response -> assertExactTargetOrigin(response.url()));
        assertThat(responses.stream()
                .filter(response -> response.status() < 200 || response.status() > 299)
                .toList()).singleElement().satisfies(response -> {
            assertThat(response.path()).endsWith("/sensitive-view");
            assertThat(response.status()).isEqualTo(403);
            assertThat(response.body()).contains("\"code\":\"RECENT_AUTH_REQUIRED\"");
        });
    }

    private void assertCsrfAndReauthenticationOrder(
            List<ObservedSecurityRequest> requests,
            UUID exportJobId
    ) {
        assertThat(requests).filteredOn(request -> request.method().equals("POST"))
                .allSatisfy(request -> assertThat(request.csrfHeader()).isNotBlank());
        assertThat(requests).allSatisfy(request -> assertExactTargetOrigin(request.url()));

        List<String> coordinates = requests.stream()
                .map(request -> request.method() + " " + request.path())
                .toList();
        int exportCreateIndex = coordinates.indexOf("POST /api/v1/audit/exports");
        int exportDownloadIndex = coordinates.indexOf(
                "GET /api/v1/audit/exports/" + exportJobId + "/download"
        );
        List<Integer> sensitiveIndexes = new ArrayList<>();
        List<Integer> reauthenticationIndexes = new ArrayList<>();
        for (int index = 0; index < coordinates.size(); index++) {
            if (coordinates.get(index).startsWith("POST /api/v1/audit/events/")
                    && coordinates.get(index).endsWith("/sensitive-view")) {
                sensitiveIndexes.add(index);
            }
            if (coordinates.get(index).equals("POST /api/v1/auth/reauthenticate")) {
                reauthenticationIndexes.add(index);
            }
        }
        assertThat(exportCreateIndex).isPositive();
        assertThat(exportDownloadIndex).isPositive();
        assertThat(sensitiveIndexes).hasSize(2);
        assertThat(reauthenticationIndexes).hasSize(3);
        assertThat(sensitiveIndexes.get(0)).isLessThan(reauthenticationIndexes.get(0));
        assertThat(reauthenticationIndexes.get(0)).isLessThan(sensitiveIndexes.get(1));
        assertThat(sensitiveIndexes.get(1)).isLessThan(reauthenticationIndexes.get(1));
        assertThat(reauthenticationIndexes.get(1)).isLessThan(exportCreateIndex);
        assertThat(exportCreateIndex).isLessThan(reauthenticationIndexes.get(2));
        assertThat(reauthenticationIndexes.get(2)).isLessThan(exportDownloadIndex);
        ObservedSecurityRequest download = requests.get(exportDownloadIndex);
        assertThat(download.downloadTokenHeader()).isNotBlank();
    }

    private void assertMetricsContainNo(String forbiddenCorpus) {
        assertThat(meterRegistry.getMeters()).allSatisfy(meter -> {
            Meter.Id id = meter.getId();
            StringBuilder material = new StringBuilder(id.getName());
            id.getTags().forEach(tag -> material
                    .append('|').append(tag.getKey()).append('=').append(tag.getValue()));
            assertThat(material.toString()).doesNotContain(forbiddenCorpus);
        });
    }

    private void observeAuditJson(
            Page page,
            List<ObservedJsonResponse> responses,
            List<String> captureFailures
    ) {
        // The response event is emitted after headers, before the body is guaranteed to be
        // available. Reading response.text() there races cancellable new-events probes and can
        // raise a PlaywrightException even though the browser intentionally aborted the stale
        // fetch. Request-finished is the first event that proves the whole body was downloaded.
        page.onRequestFinished(request -> {
            URI uri = URI.create(request.url());
            if (!uri.getPath().startsWith("/api/v1/audit")) {
                return;
            }
            try {
                Response response = request.existingResponse();
                if (response == null) {
                    captureFailures.add(uri.getPath() + ":missing-finished-response");
                    return;
                }
                String contentType = response.headerValue("content-type");
                if (contentType == null || !contentType.toLowerCase().contains("json")) {
                    return;
                }
                responses.add(new ObservedJsonResponse(
                        uri.getPath(),
                        response.status(),
                        response.text(),
                        request.url()
                ));
            } catch (RuntimeException exception) {
                captureFailures.add(uri.getPath() + ":" + exception.getClass().getSimpleName());
            }
        });
        page.onRequestFailed(request -> {
            URI uri = URI.create(request.url());
            if (!uri.getPath().startsWith("/api/v1/audit")) {
                return;
            }
            String failure = request.failure();
            if (isExpectedCancelledNewEventsProbe(request, uri, failure)) {
                return;
            }
            captureFailures.add(uri.getPath() + ":" + (failure == null ? "network-failure" : failure));
        });
    }

    private boolean isExpectedCancelledNewEventsProbe(Request request, URI uri, String failure) {
        return request.method().equals("GET")
                && uri.getPath().equals("/api/v1/audit/events/new")
                && failure != null
                && (failure.contains("ERR_ABORTED") || failure.contains("NS_BINDING_ABORTED"));
    }

    private void observeSecurityRequests(Page page, List<ObservedSecurityRequest> requests) {
        page.onRequest(request -> {
            URI uri = URI.create(request.url());
            String path = uri.getPath();
            boolean observed = path.equals("/api/v1/auth/login")
                    || path.equals("/api/v1/auth/reauthenticate")
                    || path.endsWith("/sensitive-view")
                    || path.equals("/api/v1/audit/exports")
                    || path.matches("/api/v1/audit/exports/[0-9a-f-]+/download");
            if (observed) {
                requests.add(new ObservedSecurityRequest(
                        request.method(),
                        path,
                        request.headerValue("x-xsrf-token"),
                        request.headerValue("x-audit-download-token"),
                        request.url()
                ));
            }
        });
    }

    private boolean requestIs(Response response, String method, String path) {
        return response.request().method().equals(method)
                && URI.create(response.url()).getPath().equals(path);
    }

    private static void assertExactTargetOrigin(String observedUrl) {
        URI observed = URI.create(observedUrl);
        assertThat(observed.getScheme()).isEqualTo("http");
        assertThat(observed.getHost()).isEqualTo("localhost");
        assertThat(observed.getPort()).isEqualTo(8080);
        assertThat(observedUrl).startsWith("http://localhost:8080/");
    }

    private static String queryParameter(URI uri, String name) {
        if (uri.getRawQuery() == null) {
            return null;
        }
        for (String parameter : uri.getRawQuery().split("&")) {
            String[] pair = parameter.split("=", 2);
            if (URLDecoder.decode(pair[0], StandardCharsets.UTF_8).equals(name)) {
                return pair.length == 2
                        ? URLDecoder.decode(pair[1], StandardCharsets.UTF_8)
                        : "";
            }
        }
        return null;
    }

    private static String queryR2dbcUrl() {
        return "r2dbc:postgresql://%s:%d/%s".formatted(
                POSTGRES.getHost(),
                POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT),
                POSTGRES.getDatabaseName()
        );
    }

    static final class PostgresInitializer
            implements ApplicationContextInitializer<ConfigurableApplicationContext> {

        private static final AtomicBoolean PREPARED = new AtomicBoolean();

        @Override
        public void initialize(ConfigurableApplicationContext context) {
            try {
                acquireServerLease(context);
                prepareDatabase();
                ConfigurableEnvironment environment = context.getEnvironment();
                TestPropertySourceUtils.addInlinedPropertiesToEnvironment(
                        environment,
                        "server.address=localhost",
                        "server.port=8080",
                        "spring.r2dbc.url=" + queryR2dbcUrl(),
                        "spring.r2dbc.username=" + POSTGRES.getUsername(),
                        "spring.r2dbc.password=" + POSTGRES.getPassword(),
                        "app.audit.query.database.url=" + queryR2dbcUrl(),
                        "app.audit.query.database.username=qa_audit_query",
                        "app.audit.query.database.password=" + QUERY_PASSWORD,
                        "app.audit.export.artifact-root=" + EXPORT_ROOT.toString().replace('\\', '/'),
                        "app.audit.export.encryption-key=" + EXPORT_KEY
                );
            } catch (RuntimeException | Error exception) {
                releaseServerLease();
                throw exception;
            }
        }

        private static void acquireServerLease(ConfigurableApplicationContext context) {
            ExclusiveLocalhost8080TestLease lease = ExclusiveLocalhost8080TestLease.acquire();
            if (!SERVER_LEASE.compareAndSet(null, lease)) {
                lease.close();
                throw new IllegalStateException(
                        "Audit browser server lease was initialized more than once for " + TARGET_BASE_URL
                );
            }
            DefaultSingletonBeanRegistry singletonRegistry =
                    (DefaultSingletonBeanRegistry) context.getBeanFactory();
            singletonRegistry.registerDisposableBean(
                    "auditBrowserLocalhost8080ServerLease",
                    AuditBrowserFullStackPostgresTest::releaseServerLease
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
                        CREATE ROLE qa_audit_retention_operator
                        LOGIN PASSWORD 'retention-browser-test-password'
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
                throw new IllegalStateException("Unable to prepare Audit browser PostgreSQL", exception);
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

    private static void releaseServerLease() {
        ExclusiveLocalhost8080TestLease lease = SERVER_LEASE.getAndSet(null);
        if (lease != null) {
            lease.close();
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
            WebUIController.class,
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
            DefaultAuditOutboxWriter.class,
            AuditExportController.class,
            AuditExportExceptionHandler.class,
            AuditExportService.class,
            AuditExportProperties.class,
            PostgresAuditExportJobRepository.class,
            AuditExportRowSource.class,
            EncryptedFilesystemAuditExportArtifactStore.class,
            AuditExportAuditTrail.class,
            AuditExportMetrics.class,
            AuditExportUnitOfWork.class,
            AuditExportProcessor.class,
            AuditExportSerializer.class
    })
    static class TestApplication {

        @Bean
        ReactiveUserDetailsService auditBrowserUsers() {
            return username -> ADMIN_USERNAME.equalsIgnoreCase(username)
                    ? Mono.just(principal())
                    : Mono.empty();
        }

        @Bean
        MeterRegistry auditBrowserMeterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        Clock auditBrowserClock() {
            return Clock.systemUTC();
        }

        private static IamUserPrincipal principal() {
            Instant authenticatedAt = AUTHENTICATION_IS_RECENT.get()
                    ? Instant.now()
                    : Instant.now().minus(Duration.ofMinutes(10));
            List<String> roles = List.of("ROLE_ADMIN");
            Set<String> permissions = IamPermissionCatalog.humanAdminWildcard();
            List<org.springframework.security.core.GrantedAuthority> authorities =
                    java.util.stream.Stream.concat(roles.stream(), permissions.stream())
                            .map(SimpleGrantedAuthority::new)
                            .map(org.springframework.security.core.GrantedAuthority.class::cast)
                            .toList();
            return new IamUserPrincipal(
                    ADMIN_ID,
                    IamAccountType.HUMAN,
                    IamIdentitySource.LOCAL,
                    ADMIN_USERNAME,
                    ADMIN_USERNAME,
                    ADMIN_USERNAME,
                    "{noop}" + PASSWORD,
                    IamUserStatus.ACTIVE,
                    true,
                    false,
                    null,
                    null,
                    "audit-browser-e2e",
                    authenticatedAt,
                    authenticatedAt,
                    roles,
                    permissions,
                    authorities
            );
        }
    }

    private record Seed(AuditEventEnvelope event) {
    }

    private record ObservedJsonResponse(String path, int status, String body, String url) {
    }

    private record ObservedSecurityRequest(
            String method,
            String path,
            String csrfHeader,
            String downloadTokenHeader,
            String url
    ) {
    }

    private record TrailRow(
            String eventType,
            String actorType,
            String actorId,
            String initiatorType,
            String initiatorId
    ) {
    }
}
