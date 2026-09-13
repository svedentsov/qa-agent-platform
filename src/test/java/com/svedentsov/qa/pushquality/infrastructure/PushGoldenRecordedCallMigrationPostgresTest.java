package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import db.migration.V852__Normalize_recorded_golden_calls;
import org.flywaydb.core.api.migration.Context;
import org.junit.jupiter.api.*;
import org.testcontainers.containers.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Upgrade tests use generated RAM values and isolated PostgreSQL, never file fixtures or model calls. */
@Tag("push-quality-postgres")
class PushGoldenRecordedCallMigrationPostgresTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("recorded_call_topology").withUsername("qa").withPassword("qa");
    private static final ObjectMapper JSON = new ObjectMapper();
    private Connection connection;
    private final UUID project = UUID.randomUUID(), program = UUID.randomUUID(), dataset = UUID.randomUUID();
    private final String timestamp = "2026-09-13T10:20:30.1234567+03:00";

    @BeforeAll static void start() throws Exception {
        POSTGRES.start();
        try (var db = POSTGRES.createConnection(""); var sql = db.createStatement()) {
            sql.execute("CREATE ROLE qa_runtime NOLOGIN");
        }
    }
    @AfterAll static void stop() { POSTGRES.stop(); }
    @BeforeEach void database() throws Exception {
        String name = "calls_" + UUID.randomUUID().toString().replace("-", "");
        try (var db = POSTGRES.createConnection(""); var sql = db.createStatement()) { sql.execute("CREATE DATABASE " + name); }
        connection = DriverManager.getConnection(POSTGRES.getJdbcUrl().replace(POSTGRES.getDatabaseName(), name), "qa", "qa");
        connection.setAutoCommit(false);
        try (var sql = connection.createStatement()) {
            sql.execute("""
                CREATE EXTENSION pgcrypto;
                CREATE TABLE test_case_projects(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_programs(id UUID PRIMARY KEY,project_id UUID,UNIQUE(id,project_id));
                CREATE TABLE push_quality_golden_pipeline_runs(id UUID PRIMARY KEY);
                CREATE TABLE push_quality_golden_datasets(id UUID PRIMARY KEY,project_id UUID,program_id UUID,
                    evaluator_code TEXT,UNIQUE(id,project_id,evaluator_code));
                ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT ALL ON TABLES TO qa_runtime;
                """);
            sql.execute(Files.readString(Path.of("src/main/resources/db/migration/V819__Store_golden_operator_artifacts_in_database.sql")));
            sql.execute("INSERT INTO test_case_projects VALUES ('" + project + "')");
            sql.execute("INSERT INTO push_quality_golden_programs VALUES ('" + program + "','" + project + "')");
            sql.execute("INSERT INTO push_quality_golden_datasets VALUES ('" + dataset + "','" + project + "','" + program + "','TOV_TECHNICAL')");
        }
        connection.commit();
    }
    @AfterEach void close() throws Exception { connection.rollback(); connection.close(); }

    @Test void normalizesExactResponsesPacketValuesAndUnknownOutcomeWithoutChangingOtherHistory() throws Exception {
        String key = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        ObjectNode request = request(key, false);
        String body = "Технический ответ «" + UUID.randomUUID() + "»\r\n";
        store("private-inference/" + key + "/request.json", request);
        store("private-inference/" + key + "/result.json", response(key, body));
        storeBytes("private-inference/" + key + "/operation.lock", new byte[0], "application/octet-stream");
        String unknown = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        store("private-inference/" + unknown + "/request.json", request(unknown, false));
        String source = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        store(".ai-operated-golden-source-inference-retired/" + source + "/request.json", request(source, true));
        store(".ai-operated-golden-source-inference-retired/" + source + "/result.json", response(source, body));
        store("operator-checkpoint.json", JSON.createObjectNode().put("revision", 19));
        connection.commit();
        migrate(); connection.commit();
        assertThat(count("SELECT count(*) FROM push_quality_golden_recorded_calls")).isEqualTo(3);
        assertThat(count("SELECT count(*) FROM push_quality_golden_recorded_calls WHERE outcome_code='OUTCOME_UNKNOWN'")).isOne();
        assertThat(count("SELECT count(*) FROM push_quality_golden_recorded_call_inputs")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM push_quality_golden_recorded_call_responses")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM push_quality_golden_call_migration_receipts")).isEqualTo(6);
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isOne();
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_heads")).isOne();
        try (var sql = connection.createStatement(); var rows = sql.executeQuery("""
            SELECT r.body,c.invocation_metadata->>'recordedRequestTime',c.invocation_metadata ? 'executablePath'
            FROM push_quality_golden_recorded_calls c JOIN push_quality_golden_recorded_call_responses r ON r.call_id=c.id
            """)) {
            int seen = 0;
            while (rows.next()) {
                assertThat(MessageDigest.isEqual(rows.getBytes(1), body.getBytes(StandardCharsets.UTF_8))).as("exact UTF-8 response").isTrue();
                assertThat(rows.getString(2)).isEqualTo(timestamp);
                assertThat(rows.getBoolean(3)).isFalse(); seen++;
            }
            assertThat(seen).isEqualTo(2);
        }
        assertThat(count("""
            SELECT count(*) FROM unnest(ARRAY['push_quality_golden_recorded_calls','push_quality_golden_recorded_call_inputs',
                'push_quality_golden_recorded_call_responses','push_quality_golden_call_migration_receipts']) relation
            CROSS JOIN unnest(ARRAY['INSERT','UPDATE','DELETE','TRUNCATE','REFERENCES','TRIGGER']) permission
            WHERE has_table_privilege('qa_runtime',relation,permission)
            """)).isZero();
        try (var sql = connection.createStatement()) {
            sql.execute("SET LOCAL ROLE qa_runtime");
            assertThat(count("SELECT count(*) FROM push_quality_golden_recorded_calls")).isEqualTo(3);
        }
    }

    @Test void identityMismatchRollsBackAllNewTablesAndPreservesOriginalVersions() throws Exception {
        String key = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        store("private-inference/" + key + "/request.json", request(key, false));
        ObjectNode result = response(key, UUID.randomUUID().toString());
        ((ObjectNode) result.path("core")).put("identitySha256", hash(new byte[]{42}));
        store("private-inference/" + key + "/result.json", result); connection.commit();
        assertThatThrownBy(this::migrate).hasMessage("GOLDEN_CALL_NORMALIZATION_V852_RESULT_IDENTITY_MISMATCH");
        connection.rollback();
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM pg_class WHERE relname='push_quality_golden_recorded_calls'")).isZero();
    }

    @Test void anUnrecognizedFieldCannotBeSilentlyDiscarded() throws Exception {
        String key = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        ObjectNode request = request(key, false);
        ((ObjectNode) request.path("core").path("pins")).put("unexpected", UUID.randomUUID().toString());
        store("private-inference/" + key + "/request.json", request); connection.commit();
        assertThatThrownBy(this::migrate).hasMessage("GOLDEN_CALL_NORMALIZATION_V852_UNSUPPORTED_FIELD");
        connection.rollback();
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isOne();
    }

    @Test void anOrphanResponseCannotBeDiscarded() throws Exception {
        String key = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        store("private-inference/" + key + "/result.json", response(key, UUID.randomUUID().toString())); connection.commit();
        assertThatThrownBy(this::migrate).isInstanceOf(java.sql.SQLException.class)
            .hasMessageStartingWith("GOLDEN_CALL_NORMALIZATION_V852_");
        connection.rollback();
        assertThat(count("SELECT count(*) FROM push_quality_golden_operator_artifact_versions")).isOne();
    }

    @Test void unifiedReadApiRetainsResponsesButDoesNotInventRequestsOrGrantDispatch() throws Exception {
        String key = hash(UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        String body = "Технический ответ " + UUID.randomUUID();
        store("private-inference/" + key + "/request.json", request(key, false));
        store("private-inference/" + key + "/result.json", response(key, body));
        connection.commit(); migrate(); connection.commit();
        String name = connection.getCatalog();
        var factory = io.r2dbc.spi.ConnectionFactories.get("r2dbc:postgresql://qa:qa@" + POSTGRES.getHost()
            + ":" + POSTGRES.getMappedPort(5432) + "/" + name);
        var repository = new com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenRecordedCallRepository(
            org.springframework.r2dbc.core.DatabaseClient.create(factory));
        var projects = mock(com.svedentsov.qa.pushquality.application.PushProjectScopeAuthorizer.class);
        var permissions = mock(com.svedentsov.qa.iam.security.PermissionDecisionService.class);
        var nativeJournal = mock(com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.class);
        when(projects.requireProjectAccess(any())).thenReturn(reactor.core.publisher.Mono.empty());
        when(permissions.require(anyString())).thenReturn(reactor.core.publisher.Mono.empty());
        when(nativeJournal.find(any(), any())).thenReturn(reactor.core.publisher.Mono.empty());
        when(nativeJournal.history(any(), any(), anyInt(), any())).thenReturn(reactor.core.publisher.Flux.empty());
        var reads = new com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferenceReadService(
            projects, permissions, nativeJournal, repository);
        var client = org.springframework.test.web.reactive.server.WebTestClient.bindToController(
                new com.svedentsov.qa.pushquality.evaluatorquality.api.PushGoldenInferenceController(reads))
            .webFilter(new com.svedentsov.qa.pushquality.api.PushQualityFailureApiMapper()).build();
        UUID callId = repository.history(project, dataset, 10, null).single().block().id();
        String root = "/api/v1/projects/" + project + "/push-quality/golden-inferences";
        client.get().uri(root + "?goldenDatasetId=" + dataset).exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Cache-Control", "no-store").expectBody()
            .jsonPath("$[0].id").isEqualTo(callId.toString()).jsonPath("$[0].state").isEqualTo("RECORDED")
            .jsonPath("$[0].origin").isEqualTo("RECORDED_CALL")
            .jsonPath("$[0].requestAvailable").isEqualTo(false).jsonPath("$[0].responseAvailable").isEqualTo(true)
            .jsonPath("$[0].requestMissingReason").isEqualTo("EXACT_REQUEST_NOT_RECORDED")
            .jsonPath("$[0].settings").doesNotExist().jsonPath("$[0].dispatchToken").doesNotExist();
        byte[] result = client.get().uri(root + "/" + callId + "/response").exchange().expectStatus().isOk()
            .expectHeader().valueEquals("Content-Type", "text/plain;charset=UTF-8").expectBody().returnResult().getResponseBody();
        assertThat(MessageDigest.isEqual(result, body.getBytes(StandardCharsets.UTF_8))).as("response API byte parity").isTrue();
        client.get().uri(root + "/" + callId + "/request").exchange().expectStatus().isNotFound();
        assertThatThrownBy(() -> reads.request(project, callId).block()).hasMessage("GOLDEN_EXACT_REQUEST_NOT_RECORDED");
        client.get().uri(root + "?goldenDatasetId=" + dataset + "&limit=201").exchange().expectStatus().isBadRequest();
        client.get().uri("/api/v1/projects/" + UUID.randomUUID() + "/push-quality/golden-inferences/" + callId + "/response")
            .exchange().expectStatus().isNotFound();
        assertThat(repository.history(project, UUID.randomUUID(), 10, null).collectList().block()).isEmpty();
        when(permissions.require(anyString())).thenReturn(reactor.core.publisher.Mono.error(
            new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.FORBIDDEN)));
        client.get().uri(root + "/" + callId + "/response").exchange().expectStatus().isForbidden();
        verify(nativeJournal, never()).request(any(), any());
        verify(nativeJournal, never()).claim(any(), any());
        verify(nativeJournal, never()).recover(any(), any());
    }

    private ObjectNode request(String key, boolean source) throws Exception {
        ObjectNode identity = JSON.createObjectNode();
        if (source) {
            identity.put("projectId", project.toString()).put("programId", program.toString())
                .put("goldenDatasetId", dataset.toString()).put("stage", "DIRECT_SOURCE").put("attempt", 1);
        } else {
            identity.putObject("scope").put("schemaVersion", "ai-golden-inference-operation-v1")
                .put("projectId", project.toString()).put("programId", program.toString())
                .putObject("operation").put("kind", "REVIEW").put("attempt", 1);
            var req = identity.putObject("request");
            req.putObject("scope").put("datasetId", dataset.toString()).put("role", "REVIEWER_A");
            req.putObject("packet").put("number", 1).put("createdAt", timestamp).putArray("inputs")
                .addObject().put("unitId", UUID.randomUUID().toString()).put("input", UUID.randomUUID().toString());
        }
        var doc = JSON.createObjectNode();
        var core = doc.putObject("core").put("operationKey", key).put("identitySha256", key)
            .put("state", "IN_FLIGHT").put("createdAt", timestamp);
        var pins = core.putObject("pins").put("operationKey", key).put("promptSha256", key)
            .put("schemaVersion", "ai-golden-durable-inference-identity-v1").put("executablePath", "retired")
            .put("timeoutSeconds", 15).put("argumentsSha256", key).put("executableSha256", key);
        pins.set("identity", identity); pins.putArray("adapterFileInputs");
        doc.put("sha256", hash(JSON.writeValueAsBytes(core))); return doc;
    }
    private ObjectNode response(String key, String value) throws Exception {
        var doc = JSON.createObjectNode();
        var core = doc.putObject("core").put("operationKey", key).put("identitySha256", key)
            .put("code", "RESULT").put("completedAt", timestamp).put("rawResponse", value);
        doc.put("sha256", hash(JSON.writeValueAsBytes(core))); return doc;
    }
    private void store(String key, ObjectNode value) throws Exception { storeBytes(key, JSON.writeValueAsBytes(value), "application/json"); }
    private void storeBytes(String key, byte[] bytes, String type) throws Exception {
        try (var insert = connection.prepareStatement("""
            INSERT INTO push_quality_golden_operator_artifact_versions(project_id,program_id,artifact_key,revision,payload,payload_sha256,content_type)
            VALUES (?,?,?,1,?,?,?)
            """)) {
            insert.setObject(1, project); insert.setObject(2, program); insert.setString(3, key);
            insert.setBytes(4, bytes); insert.setString(5, hash(bytes)); insert.setString(6, type); insert.executeUpdate();
        }
        try (var insert = connection.prepareStatement("INSERT INTO push_quality_golden_operator_artifact_heads VALUES (?,?,?,1)")) {
            insert.setObject(1, project); insert.setObject(2, program); insert.setString(3, key); insert.executeUpdate();
        }
    }
    private void migrate() throws Exception {
        Context context = mock(Context.class); when(context.getConnection()).thenReturn(connection);
        new V852__Normalize_recorded_golden_calls().migrate(context);
    }
    private long count(String query) throws Exception {
        try (var sql = connection.createStatement(); var rows = sql.executeQuery(query)) { rows.next(); return rows.getLong(1); }
    }
    private static String hash(byte[] value) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value)); }
}
