package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.svedentsov.qa.iam.security.PermissionDecisionService;
import com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer;
import com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenInferenceController;
import com.svedentsov.qa.pushquality.evaluatorquality.application.*;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.HttpPushGoldenInferenceTransport;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenInferenceRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenRecordedCallRepository;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenPipelineRunRepository;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.*;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.*;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_EVALUATION_READ;
import static com.svedentsov.qa.iam.domain.IamPermissionCatalog.PUSH_QUALITY_GOLDEN_CURATE;

/** Real PostgreSQL + real Java HTTP transport; synthetic provider data exists only in memory. */
@Tag("push-quality-postgres")
class PushGoldenNativeInferencePostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("golden_native").withUsername("qa").withPassword("qa");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static DatabaseClient database;
    private static R2dbcTransactionManager transactions;
    private static PostgresPushGoldenPipelineRunRepository runs;
    private static final PushGoldenInferenceProtocol PROTOCOL = new PushGoldenInferenceProtocol();
    private HttpServer http;
    private ExecutorService executor;
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<byte[]> lastRequest = new AtomicReference<>();
    private final AtomicReference<Handler> handler = new AtomicReference<>();
    private PushGoldenInferenceService service;
    private PostgresPushGoldenInferenceRepository journal;

    @FunctionalInterface interface Handler { void respond(HttpExchange exchange, byte[] body) throws Exception; }
    record Scope(UUID project, UUID program, UUID dataset, UUID version, UUID grant, Lease lease, String key) { }

    @BeforeAll
    static void initialize() throws Exception {
        POSTGRES.start();
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), "qa", "qa");
             var statement = connection.createStatement()) {
            statement.execute("CREATE EXTENSION pgcrypto");
            statement.execute("CREATE ROLE qa_runtime NOLOGIN");
            statement.execute("CREATE TABLE test_case_projects(id UUID PRIMARY KEY)");
            statement.execute("""
                CREATE TABLE push_quality_golden_programs(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL REFERENCES test_case_projects(id),
                    status TEXT NOT NULL, UNIQUE(id,project_id))
                """);
            statement.execute("""
                CREATE TABLE push_quality_golden_datasets(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL, program_id UUID NOT NULL,
                    evaluator_code TEXT NOT NULL, status TEXT NOT NULL, authority_model TEXT NOT NULL,
                    authority_manifest_hash TEXT NOT NULL, UNIQUE(id,project_id,evaluator_code))
                """);
            statement.execute("""
                CREATE TABLE push_quality_golden_ai_principal_grants(
                    id UUID PRIMARY KEY, project_id UUID NOT NULL, principal_user_id UUID NOT NULL,
                    workflow_role TEXT NOT NULL, provider TEXT NOT NULL, model TEXT NOT NULL, revoked_at TIMESTAMPTZ,
                    instruction_hash CHAR(64) NOT NULL)
                """);
            statement.execute("""
                CREATE TABLE push_quality_golden_dataset_participants(
                    ai_principal_grant_id UUID NOT NULL, project_id UUID NOT NULL, principal_user_id UUID,
                    participant_user_id UUID NOT NULL, participant_role TEXT NOT NULL, principal_type TEXT NOT NULL,
                    revoked_at TIMESTAMPTZ, golden_dataset_id UUID NOT NULL, evaluator_code TEXT NOT NULL)
                """);
            statement.execute(Files.readString(Path.of("src/main/resources/db/migration/V815__Persist_golden_pipeline_run_heartbeats.sql")));
            // Exercise installations that historically granted overly broad default table rights.
            statement.execute("ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO qa_runtime");
            statement.execute(Files.readString(Path.of("src/main/resources/db/migration/V830__Create_platform_golden_inference_journal.sql")));
            statement.execute(Files.readString(Path.of("src/main/resources/db/migration/V834__Persist_golden_role_instruction_snapshots.sql")));
            statement.execute(Files.readString(Path.of("src/main/resources/db/migration/V835__Freeze_native_golden_inference_settings.sql")));
            statement.execute(Files.readString(Path.of("src/main/resources/db/migration/V819__Store_golden_operator_artifacts_in_database.sql")));
            connection.setAutoCommit(false);
            var migrationContext = mock(org.flywaydb.core.api.migration.Context.class);
            when(migrationContext.getConnection()).thenReturn(connection);
            new db.migration.V852__Normalize_recorded_golden_calls().migrate(migrationContext);
            connection.commit();
        }
        var factory = ConnectionFactories.get("r2dbc:postgresql://qa:qa@" + POSTGRES.getHost() + ":"
            + POSTGRES.getMappedPort(5432) + "/golden_native");
        database = DatabaseClient.create(factory);
        transactions = new R2dbcTransactionManager(factory);
        runs = new PostgresPushGoldenPipelineRunRepository(database, transactions);
    }

    @AfterAll
    static void closeDatabase() { POSTGRES.stop(); }

    @BeforeEach
    void startHttp() throws Exception {
        executor = Executors.newVirtualThreadPerTaskExecutor();
        http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        http.setExecutor(executor);
        handler.set((exchange, request) -> reply(exchange, success(request)));
        http.createContext("/api/chat", exchange -> {
            calls.incrementAndGet();
            byte[] bytes = exchange.getRequestBody().readAllBytes();
            lastRequest.set(bytes);
            try { handler.get().respond(exchange, bytes); }
            catch (Exception ignored) { /* The transport observes the real closed connection. */ }
            finally { exchange.close(); }
        });
        http.start();
        journal = repository();
        service = new PushGoldenInferenceService(journal, transport(), PROTOCOL);
    }

    @AfterEach
    void stopHttp() { http.stop(0); executor.shutdownNow(); }

    @Test
    void concurrentJavaWorkersSendOnceAndReplayExactDatabaseResponseAfterLostAcknowledgement() throws Exception {
        Scope scope = scope(Duration.ofMinutes(5),10);
        Request request = request(scope, 1, packet(), 10);
        var anotherWorker = new PushGoldenInferenceService(repository(), transport(), PROTOCOL);
        List<Operation> observations = Mono.zip(service.execute(scope.lease(), request),
                anotherWorker.execute(scope.lease(), request))
            .map(pair -> List.of(pair.getT1(), pair.getT2())).block(Duration.ofSeconds(20));
        assertThat(observations).hasSize(2);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
            assertThat(journal.find(scope.project(), request.operationId()).block().state()).isEqualTo(State.SUCCEEDED));
        assertThat(calls.get()).isOne();
        assertThat(MessageDigest.isEqual(request.body(), lastRequest.get())).as("exact UTF-8 request bytes").isTrue();
        JsonNode transportRequest = JSON.readTree(lastRequest.get());
        assertThat(transportRequest.path("model").asText()).isEqualTo(request.settings().model());
        assertThat(transportRequest.path("options").path("temperature").decimalValue())
            .isEqualByComparingTo(request.settings().temperature());
        assertThat(journal.find(scope.project(), request.operationId()).block().settings()).isEqualTo(request.settings());
        Settings changedTemperature = new Settings(request.settings().provider(), request.settings().model(),
            request.settings().contextTokens(), request.settings().maximumOutputTokens(),
            request.settings().temperature().add(new BigDecimal("0.01")), request.settings().timeoutSeconds());
        assertThat(PushGoldenInferenceSettingsPort.fingerprint(changedTemperature))
            .isNotEqualTo(PushGoldenInferenceSettingsPort.fingerprint(request.settings()));
        assertThat(MessageDigest.isEqual(request.body(), journal.request(scope.project(), request.operationId()).block().body()))
            .as("committed request byte parity").isTrue();
        Response response = journal.response(scope.project(), request.operationId()).block();
        assertThat(response).isNotNull();
        assertThat(service.execute(scope.lease(), request).block().state()).isEqualTo(State.SUCCEEDED);
        assertThat(repository().complete(scope.project(), response).block().state()).isEqualTo(State.SUCCEEDED);
        assertThat(calls.get()).isOne();
        assertThat(eventCount(request.operationId())).isEqualTo(3);
        assertThat(journal.find(UUID.randomUUID(), request.operationId()).block()).isNull();
        assertThat(journal.request(UUID.randomUUID(), request.operationId()).block()).isNull();
        assertThat(journal.response(UUID.randomUUID(), request.operationId()).block()).isNull();
        assertThat(journal.history(scope.project(), scope.dataset(), 50, null).collectList().block()).hasSize(1);
        assertThatThrownBy(() -> database.sql("""
                UPDATE push_quality_golden_inference_requests SET body=body WHERE operation_id=:id
                """).bind("id", request.operationId()).fetch().rowsUpdated().block()).hasMessageContaining("immutable");
        assertThatThrownBy(() -> database.sql("""
                DELETE FROM push_quality_golden_inference_responses WHERE operation_id=:id
                """).bind("id", request.operationId()).fetch().rowsUpdated().block()).hasMessageContaining("immutable");
        assertThat(database.sql("""
                SELECT has_table_privilege('qa_runtime','push_quality_golden_inference_requests','DELETE,TRUNCATE,UPDATE') AS allowed
                """).map((row, ignored) -> row.get("allowed", Boolean.class)).one().block()).isFalse();
    }

    @Test
    void killedJvmWithCommittedResponseReplaysFromDatabaseInTwoFreshProcesses() throws Exception {
        Scope scope = scope(Duration.ofSeconds(10), 15);
        Request request = request(scope, 1, packet(), 15);
        journal.prepare(scope.lease(), request).block(Duration.ofSeconds(10));
        try (var forks = new GoldenInferenceFork()) {
            Process original = fork(forks, scope.lease(), request.operationId(), State.SUCCEEDED, true);
            await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
                assertThat(original.isAlive()).as("original JVM remains alive until forcibly killed").isTrue();
                assertThat(journal.find(scope.project(), request.operationId()).block().state()).isEqualTo(State.SUCCEEDED);
            });
            Response committed = journal.response(scope.project(), request.operationId()).block();
            assertThat(committed).isNotNull();
            assertThat(calls.get()).isOne();
            original.destroyForcibly();
            assertThat(original.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(original.exitValue()).isNotZero();

            Lease recovered = resumeExpired(scope);
            Process first = fork(forks, recovered, request.operationId(), State.SUCCEEDED, false);
            Process second = fork(forks, recovered, request.operationId(), State.SUCCEEDED, false);
            assertThat(first.pid()).isNotEqualTo(second.pid());
            assertThat(first.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(second.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(first.exitValue()).isZero();
            assertThat(second.exitValue()).isZero();
            assertThat(calls.get()).as("restarted JVMs never redispatch a committed result").isOne();
            assertThat(MessageDigest.isEqual(committed.body(), journal.response(scope.project(), request.operationId()).block().body()))
                .as("response survives physical process death byte-for-byte").isTrue();
            assertThat(MessageDigest.isEqual(request.body(), journal.request(scope.project(), request.operationId()).block().body()))
                .as("the exact DB request is retained").isTrue();
            assertThat(eventCount(request.operationId())).isEqualTo(3);
            assertThat(journal.history(scope.project(), scope.dataset(), 50, null).collectList().block()).hasSize(1);
        }
    }

    @Test
    void killedInFlightJvmIsRecoveredAsUnknownWithoutDispatchByCompetingProcesses() throws Exception {
        Scope scope = scope(Duration.ofSeconds(10), 15);
        Request request = request(scope, 1, packet(), 15);
        journal.prepare(scope.lease(), request).block(Duration.ofSeconds(10));
        CountDownLatch received = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        handler.set((exchange, body) -> {
            received.countDown();
            release.await(40, TimeUnit.SECONDS);
            reply(exchange, success(body));
        });
        try (var forks = new GoldenInferenceFork()) {
            Process original = fork(forks, scope.lease(), request.operationId(), State.SUCCEEDED, false);
            assertThat(received.await(30, TimeUnit.SECONDS)).as("provider observed the actual child JVM request").isTrue();
            Operation inFlight = journal.find(scope.project(), request.operationId()).block();
            assertThat(inFlight.state()).isEqualTo(State.IN_FLIGHT);
            assertThat(original.isAlive()).isTrue();
            original.destroyForcibly();
            assertThat(original.waitFor(10, TimeUnit.SECONDS)).isTrue();
            assertThat(original.exitValue()).isNotZero();
            release.countDown();
            assertThat(journal.response(scope.project(), request.operationId()).block()).isNull();
            await().atMost(Duration.ofSeconds(25)).until(() -> Instant.now().isAfter(inFlight.dispatchDeadline()));
            Lease recovered = resumeExpired(scope);
            Process first = fork(forks, recovered, request.operationId(), State.UNKNOWN, false);
            Process second = fork(forks, recovered, request.operationId(), State.UNKNOWN, false);
            assertThat(first.pid()).isNotEqualTo(second.pid());
            assertThat(first.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(second.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(first.exitValue()).isZero();
            assertThat(second.exitValue()).isZero();
            var unknown = journal.find(scope.project(), request.operationId()).block();
            assertThat(unknown.state()).isEqualTo(State.UNKNOWN);
            assertThat(unknown.failureCode()).isEqualTo("GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
            assertThat(unknown.dispatchToken()).isEqualTo(inFlight.dispatchToken());
            assertThat(calls.get()).as("uncertainty never grants a second HTTP dispatch").isOne();
            assertThat(journal.response(scope.project(), request.operationId()).block()).isNull();
            assertThat(eventCount(request.operationId())).isEqualTo(3);
            assertThatThrownBy(() -> service.dispatch(scope.lease(), request.operationId()).block())
                .hasMessageContaining("GOLDEN_INFERENCE_OWNER_FENCED");
        } finally {
            release.countDown();
        }
    }

    private Process fork(GoldenInferenceFork forks, Lease lease, UUID operationId,
                         State expected, boolean waitAfterCommit) throws Exception {
        return forks.start("r2dbc:postgresql://qa:qa@" + POSTGRES.getHost() + ":"
            + POSTGRES.getMappedPort(5432) + "/golden_native",
            "http://127.0.0.1:" + http.getAddress().getPort(), lease, operationId, expected, waitAfterCommit);
    }

    private Lease resumeExpired(Scope scope) {
        await().atMost(Duration.ofSeconds(20)).until(() -> runs.find(scope.project(), scope.lease().runId())
            .block().leaseUntil().isBefore(Instant.now()));
        Instant now = Instant.now();
        var next = runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(scope.lease().runId(),
            scope.project(), scope.program(), scope.key(), scope.key(), scope.key(), "restarted-jvm", UUID.randomUUID(),
            1, now, now.plusSeconds(120))).block(Duration.ofSeconds(10));
        assertThat(next.fenceGeneration()).isGreaterThan(scope.lease().fenceGeneration());
        return new Lease(scope.project(), scope.program(), next.id(), next.workerId(),
            next.fencingToken(), next.fenceGeneration());
    }

    @Test
    void crashAfterClaimNeverRedispatchesAndExactLateReceiptSurvivesOwnerChange() throws Exception {
        Scope scope = scope(Duration.ofSeconds(2),1);
        String packet = packet();
        Request request = request(scope, 1, packet, 1);
        journal.prepare(scope.lease(), request).block();
        Claim original = journal.claim(scope.lease(), request.operationId()).block();
        assertThat(original.acquired()).isTrue();
        // No HTTP response is assumed. Wait for the actual DB deadlines, then reclaim through the real run repository.
        await().atMost(Duration.ofSeconds(6)).until(() -> runs.find(scope.project(), scope.lease().runId())
            .block().leaseUntil().isBefore(Instant.now()));
        Instant now = Instant.now();
        var next = runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(scope.lease().runId(),
            scope.project(), scope.program(), scope.key(), scope.key(), scope.key(), "worker-b", UUID.randomUUID(),
            1, now, now.plusSeconds(120))).block();
        Lease recoveredLease = new Lease(scope.project(), scope.program(), next.id(), next.workerId(),
            next.fencingToken(), next.fenceGeneration());
        var restarted = new PushGoldenInferenceService(repository(), transport(), PROTOCOL);
        Operation unknown = restarted.execute(recoveredLease, request).block();
        assertThat(unknown.state()).isEqualTo(State.UNKNOWN);
        assertThat(unknown.failureCode()).isEqualTo("GOLDEN_INFERENCE_UNKNOWN_IN_FLIGHT");
        assertThat(calls.get()).isZero();
        assertThatThrownBy(() -> restarted.execute(recoveredLease, request(scope, 2, packet, 1)).block())
            .hasMessageContaining("GOLDEN_INFERENCE_RETRY_NOT_ADMISSIBLE");
        assertThatThrownBy(() -> service.execute(scope.lease(), request).block())
            .hasMessageContaining("GOLDEN_INFERENCE_OWNER_FENCED");
        Response receipt = PROTOCOL.validateResponse(request, original.operation().dispatchToken(),
            200, success(request.body()), 10);
        Operation resolved = journal.complete(scope.project(), receipt).block();
        assertThat(resolved.state()).isEqualTo(State.SUCCEEDED);
        assertThat(eventCount(request.operationId())).isEqualTo(4);
        assertThat(calls.get()).isZero();
        assertThat(runs.find(scope.project(), next.id()).block().fenceGeneration()).isEqualTo(next.fenceGeneration());
    }

    @Test
    void rejectedSchemaAllowsOnlyBoundedKnownRetryAndKeepsRejectedResponse() throws Exception {
        Scope scope = scope(Duration.ofMinutes(5),10);
        String packet = packet();
        Request first = request(scope, 1, packet, 10);
        handler.set((exchange, body) -> {
            var envelope = (com.fasterxml.jackson.databind.node.ObjectNode) JSON.readTree(success(body));
            envelope.withObject("/message").put("content", JSON.writeValueAsString(Map.of("unexpected", UUID.randomUUID())));
            reply(exchange, JSON.writeValueAsBytes(envelope));
        });
        Operation rejected = service.execute(scope.lease(), first).block();
        assertThat(rejected.state()).isEqualTo(State.REJECTED);
        assertThat(rejected.failureCode()).isEqualTo("GOLDEN_INFERENCE_OUTPUT_SCHEMA_INVALID");
        String rejectedHash = journal.response(scope.project(), first.operationId()).block().bodySha256();
        handler.set((exchange, body) -> reply(exchange, success(body)));
        Request second = request(scope, 2, packet, 10);
        assertThat(service.execute(scope.lease(), second).block().state()).isEqualTo(State.SUCCEEDED);
        assertThat(calls.get()).isEqualTo(2);
        assertThat(journal.response(scope.project(), first.operationId()).block().bodySha256()).isEqualTo(rejectedHash);
        assertThatThrownBy(() -> service.execute(scope.lease(), request(scope, 3, packet, 10)).block())
            .hasMessageContaining("GOLDEN_INFERENCE_RETRY_NOT_ADMISSIBLE");
        Request changed = PROTOCOL.prepare(first.binding(), first.settings(), UUID.randomUUID().toString(), schema());
        assertThat(changed.operationId()).isEqualTo(first.operationId());
        assertThatThrownBy(() -> service.execute(scope.lease(), changed).block())
            .hasMessageContaining("GOLDEN_INFERENCE_IDENTITY_DRIFT");
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void transportDisconnectIsRecordedAsUnknownWithoutAutomaticHttpRetry() {
        Scope scope = scope(Duration.ofMinutes(5),5);
        Request request = request(scope, 1, packet(), 5);
        handler.set((exchange, body) -> exchange.close());
        Operation unknown = service.execute(scope.lease(), request).block(Duration.ofSeconds(15));
        assertThat(unknown.state()).isEqualTo(State.UNKNOWN);
        assertThat(calls.get()).isOne();
        assertThat(new PushGoldenInferenceService(repository(), transport(), PROTOCOL)
            .execute(scope.lease(), request).block().state()).isEqualTo(State.UNKNOWN);
        assertThat(calls.get()).isOne();
        assertThat(journal.response(scope.project(), request.operationId()).block().body()).isNull();
    }

    @Test
    void clientCancellationDoesNotDiscardAcceptedResponseOrCauseAnotherDispatch() throws Exception {
        Scope scope = scope(Duration.ofMinutes(5),10);
        Request request = request(scope, 1, packet(), 10);
        CountDownLatch received = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        handler.set((exchange, body) -> {
            received.countDown();
            if (release.await(5, TimeUnit.SECONDS)) reply(exchange, success(body));
        });
        var subscription = service.execute(scope.lease(), request).subscribe();
        assertThat(received.await(5, TimeUnit.SECONDS)).isTrue();
        subscription.dispose();
        release.countDown();
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
            assertThat(journal.find(scope.project(), request.operationId()).block().state()).isEqualTo(State.SUCCEEDED));
        assertThat(calls.get()).isOne();
        assertThat(journal.response(scope.project(), request.operationId()).block()).isNotNull();
    }

    @Test
    void nativeValidationRejectsTruncationMalformedUtf8AndExternalSchemasBeforeAdmission() throws Exception {
        Scope scope = scope(Duration.ofMinutes(5),10);
        Request request = request(scope, 1, packet(), 10);
        var truncated = (com.fasterxml.jackson.databind.node.ObjectNode) JSON.readTree(success(request.body()));
        truncated.put("done_reason", "length");
        assertThat(PROTOCOL.validateResponse(request, UUID.randomUUID(), 200, JSON.writeValueAsBytes(truncated), 1).outcome())
            .isEqualTo(State.REJECTED);
        truncated.put("done_reason", "stop").put("eval_count", request.settings().maximumOutputTokens());
        assertThat(PROTOCOL.validateResponse(request, UUID.randomUUID(), 200, JSON.writeValueAsBytes(truncated), 1).failureCode())
            .isEqualTo("GOLDEN_INFERENCE_TOKEN_BUDGET_EXHAUSTED");
        byte[] invalid = {(byte) 0xC3, (byte) 0x28};
        assertThat(PROTOCOL.validateResponse(request, UUID.randomUUID(), 200, invalid, 1).outcome()).isEqualTo(State.REJECTED);
        var external = schema().deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode) external).put("$ref", "https://example.invalid/schema");
        assertThatThrownBy(() -> PROTOCOL.prepare(request.binding(), request.settings(), UUID.randomUUID().toString(), external))
            .hasMessageContaining("GOLDEN_INFERENCE_EXTERNAL_SCHEMA_FORBIDDEN");
        assertThat(calls.get()).isZero();
    }

    @Test
    void dispatchRequiresTheExactActiveRoleGrantEvenAfterRequestPreparation() {
        Scope scope = scope(Duration.ofMinutes(5),10);
        Request request = request(scope, 1, packet(), 10);
        journal.prepare(scope.lease(), request).block();
        database.sql("UPDATE push_quality_golden_ai_principal_grants SET revoked_at=clock_timestamp() WHERE id=:id")
            .bind("id", scope.grant()).fetch().rowsUpdated().block();
        assertThatThrownBy(() -> service.dispatch(scope.lease(), request.operationId()).block())
            .hasMessageContaining("GOLDEN_INFERENCE_AUTHORITY_MISMATCH");
        assertThat(calls.get()).isZero();
        assertThat(journal.find(scope.project(), request.operationId()).block().state()).isEqualTo(State.PREPARED);
        assertThat(eventCount(request.operationId())).isOne();
    }

    @Test
    void platformReadApiReturnsExactBytesAndMetadataWithoutDispatchCapabilities() {
        Scope scope = scope(Duration.ofMinutes(5),10);
        Request request = request(scope, 1, packet(), 10);
        service.execute(scope.lease(), request).block();
        var projects = mock(PushProjectScopeAuthorizer.class);
        var permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(scope.project())).thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_GOLDEN_CURATE)).thenReturn(Mono.empty());
        var reads = new PushGoldenInferenceReadService(projects, permissions, repository(),
            new PostgresPushGoldenRecordedCallRepository(database));
        WebTestClient client = WebTestClient.bindToController(new PushGoldenInferenceController(reads)).build();
        String root = "/api/v1/projects/" + scope.project() + "/push-quality/golden-inferences";
        client.get().uri(root + "?goldenDatasetId=" + scope.dataset() + "&limit=200").exchange().expectStatus().isOk()
            .expectBody().jsonPath("$[0].id").isEqualTo(request.operationId().toString());
        client.get().uri(root + "/" + request.operationId()).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store").expectBody()
            .jsonPath("$.state").isEqualTo("SUCCEEDED")
            .jsonPath("$.goldenDatasetId").isEqualTo(scope.dataset().toString())
            .jsonPath("$.dispatchToken").doesNotExist().jsonPath("$.fencingToken").doesNotExist();
        byte[] actual = client.get().uri(root + "/" + request.operationId() + "/request").exchange()
            .expectStatus().isOk().expectHeader().valueEquals("Cache-Control", "no-store")
            .expectBody().returnResult().getResponseBody();
        assertThat(MessageDigest.isEqual(request.body(), actual)).as("HTTP request readback parity").isTrue();
        byte[] response = client.get().uri(root + "/" + request.operationId() + "/response").exchange()
            .expectStatus().isOk().expectBody().returnResult().getResponseBody();
        assertThat(MessageDigest.isEqual(journal.response(scope.project(), request.operationId()).block().body(), response))
            .as("HTTP response readback parity").isTrue();
        verify(permissions, times(2)).require(PUSH_QUALITY_GOLDEN_CURATE);
        verify(permissions, times(2)).require(PUSH_QUALITY_EVALUATION_READ);
        assertThat(calls.get()).isOne();
    }

    @Test
    void pagesAllMixedHistoryWithUnsignedUuidOrderAndStableCursorDuringNewInsertions() {
        Scope scope = scope(Duration.ofMinutes(5), 10);
        Request request = request(scope, 1, packet(), 10);
        var operation = journal.prepare(scope.lease(), request).block();
        var expected = new java.util.ArrayList<UUID>();
        expected.add(operation.id());
        for (int i = 0; i < 341; i++) {
            UUID id = new UUID(i % 2 == 0 ? 0L : Long.MIN_VALUE, i + 1L);
            insertRecordedHistory(scope, id, operation.createdAt());
            expected.add(id);
        }
        expected.sort(java.util.Comparator.comparing(UUID::toString));
        var projects = mock(PushProjectScopeAuthorizer.class);
        var permissions = mock(PermissionDecisionService.class);
        when(projects.requireProjectAccess(any())).thenReturn(Mono.empty());
        when(permissions.require(PUSH_QUALITY_EVALUATION_READ)).thenReturn(Mono.empty());
        var reads = new PushGoldenInferenceReadService(projects, permissions, journal,
            new PostgresPushGoldenRecordedCallRepository(database));
        var actual = new java.util.ArrayList<UUID>();
        var page = reads.history(scope.project(), scope.dataset(), 50, null).collectList().block();
        UUID newId = UUID.randomUUID();
        insertRecordedHistory(scope, newId, operation.createdAt().plusSeconds(1));
        int pages = 0;
        while (!page.isEmpty()) {
            assertThat(++pages).isLessThanOrEqualTo(8);
            assertThat(page.size()).isLessThanOrEqualTo(50);
            actual.addAll(page.stream().map(PushGoldenInferenceHistoryEntry::id).toList());
            page = reads.history(scope.project(), scope.dataset(), 50, page.getLast().id()).collectList().block();
        }
        assertThat(actual).containsExactlyElementsOf(expected);
        assertThat(reads.history(scope.project(), scope.dataset(), 50, null).next().block().id()).isEqualTo(newId);
        assertThatThrownBy(() -> reads.history(scope.project(), UUID.randomUUID(), 50, operation.id()).collectList().block())
            .hasMessage("GOLDEN_INFERENCE_RECORD_NOT_FOUND");
        assertThatThrownBy(() -> reads.history(UUID.randomUUID(), scope.dataset(), 50, operation.id()).collectList().block())
            .hasMessage("GOLDEN_INFERENCE_RECORD_NOT_FOUND");
        assertThat(calls.get()).isZero();
    }

    private void insertRecordedHistory(Scope scope, UUID id, Instant createdAt) {
        database.sql("""
            INSERT INTO push_quality_golden_recorded_calls
                (id,project_id,program_id,golden_dataset_id,evaluator_code,operation_key,identity_sha256,
                 stage,workflow_role,attempt,outcome_code,request_created_at,prompt_sha256,invocation_metadata,
                 operation_binding,request_binding,packet_metadata,source_request,reconciliation,request_seal_sha256)
            VALUES (:id,:project,:program,:dataset,'TOV_NATIVE',:hash,:hash,'ANNOTATION','REVIEWER_A',1,
                'OUTCOME_UNKNOWN',:created,:hash,'{}','{}','{}','{}','{}','{}',:hash)
            """).bind("id", id).bind("project", scope.project()).bind("program", scope.program())
            .bind("dataset", scope.dataset()).bind("created", createdAt)
            .bind("hash", PushGoldenInferenceProtocol.sha256(id.toString().getBytes(StandardCharsets.UTF_8)))
            .fetch().rowsUpdated().block();
    }

    private Scope scope(Duration leaseDuration,int timeout) {
        UUID project = UUID.randomUUID(), program = UUID.randomUUID(), dataset = UUID.randomUUID(), run = UUID.randomUUID();
        UUID grant = UUID.randomUUID(), principal = UUID.randomUUID();
        String key = packet();
        database.sql("INSERT INTO test_case_projects VALUES (:id)").bind("id", project).fetch().rowsUpdated().block();
        database.sql("INSERT INTO push_quality_golden_programs VALUES (:id,:project,'FROZEN')")
            .bind("id", program).bind("project", project).fetch().rowsUpdated().block();
        database.sql("INSERT INTO push_quality_golden_datasets VALUES (:id,:project,:program,'TOV_NATIVE','FROZEN','AI_OPERATED',:hash)")
            .bind("id", dataset).bind("project", project).bind("program", program).bind("hash", key).fetch().rowsUpdated().block();
        String instruction="Isolated technical reviewer instruction\r\n"+UUID.randomUUID();
        var createGrant=database.sql("""
                INSERT INTO push_quality_golden_ai_principal_grants VALUES
                (:id,:project,:principal,'REVIEWER_A','LOCAL_AI','native-test-model',NULL,:hash)
                """).bind("id", grant).bind("project", project).bind("principal", principal)
            .bind("hash",PushGoldenInferenceProtocol.sha256(instruction.getBytes(StandardCharsets.UTF_8))).fetch().rowsUpdated();
        var createInstruction=database.sql("""
                INSERT INTO push_quality_golden_ai_role_instructions(principal_grant_id,project_id,instruction_hash,instruction_text)
                SELECT id,project_id,instruction_hash,:text FROM push_quality_golden_ai_principal_grants WHERE id=:grant
                """).bind("grant",grant).bind("text",instruction).fetch().rowsUpdated();
        org.springframework.transaction.reactive.TransactionalOperator.create(transactions)
            .transactional(createGrant.then(createInstruction)).block();
        database.sql("""
                INSERT INTO push_quality_golden_dataset_participants(
                    ai_principal_grant_id,project_id,participant_user_id,participant_role,principal_type,
                    golden_dataset_id,evaluator_code)
                VALUES (:grant,:project,:principal,'REVIEWER_A','AI_AGENT',:dataset,'TOV_NATIVE')
                """).bind("grant", grant).bind("project", project).bind("principal", principal)
            .bind("dataset", dataset).fetch().rowsUpdated().block();
        Instant now = Instant.now();
        var started = runs.startOrResume(new PushGoldenPipelineRunPort.StartCommand(run, project, program,
            key, key, key, "worker-a", UUID.randomUUID(), 1, now, now.plus(leaseDuration))).block();
        var lease=new Lease(project,program,run,started.workerId(),started.fencingToken(),started.fenceGeneration());
        new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenInferenceSettingsRepository(database,transactions)
            .freeze(lease,dataset,"REVIEWER_A",grant,
                new Settings("LOCAL_AI","native-test-model",32768,8192,new BigDecimal("0.35"),timeout)).block();
        return new Scope(project, program, dataset, UUID.randomUUID(), grant,lease,key);
    }

    private Request request(Scope scope, int attempt, String packet, int timeout) {
        Binding binding = new Binding(scope.project(), scope.program(), scope.dataset(), "TOV_NATIVE",
            scope.version(), "ANNOTATION", "REVIEWER_A", packet, attempt, scope.grant(), scope.key(), scope.key());
        Settings settings = new Settings("LOCAL_AI", "native-test-model", 32768, 8192, new BigDecimal("0.35"), timeout);
        // Source-like content is synthesized in memory; no Golden values or fixture files are used.
        String prompt = scope.dataset() + Character.toString(0x430) + Character.toString(0x451) + "\r\n" + packet;
        return PROTOCOL.prepare(binding, settings, prompt, schema());
    }

    private static JsonNode schema() {
        return JSON.valueToTree(Map.of("type", "object", "properties", Map.of("answer", Map.of("type","string")),
            "required", List.of("answer"), "additionalProperties", false));
    }

    private static byte[] success(byte[] request) throws Exception {
        String model = JSON.readTree(request).path("model").asText();
        return JSON.writeValueAsBytes(Map.of("model", model, "done", true, "done_reason", "stop",
            "prompt_eval_count", 40, "eval_count", 25,
            "message", Map.of("role", "assistant", "content", JSON.writeValueAsString(Map.of("answer", UUID.randomUUID())))));
    }

    private static void reply(HttpExchange exchange, byte[] response) throws Exception {
        exchange.getResponseHeaders().set("Content-Type","application/json");
        exchange.sendResponseHeaders(200, response.length);
        exchange.getResponseBody().write(response);
    }

    private HttpPushGoldenInferenceTransport transport() {
        return new HttpPushGoldenInferenceTransport(WebClient.builder(), "http://127.0.0.1:" + http.getAddress().getPort(), "LOCAL_AI");
    }
    private static PostgresPushGoldenInferenceRepository repository() {
        return new PostgresPushGoldenInferenceRepository(database, transactions);
    }
    private static String packet() {
        return PushGoldenInferenceProtocol.sha256(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
    }
    private static long eventCount(UUID id) {
        return database.sql("SELECT count(*) AS n FROM push_quality_golden_inference_events WHERE operation_id=:id")
            .bind("id", id).map((row, ignored) -> row.get("n", Long.class)).one().block();
    }
}
