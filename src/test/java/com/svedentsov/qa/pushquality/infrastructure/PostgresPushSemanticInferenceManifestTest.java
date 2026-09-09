package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.Exchange;
import com.svedentsov.qa.pushquality.application.PushSemanticResolvedInferenceManifest;
import com.svedentsov.qa.pushquality.application.PushSemanticTransportSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ModelConfiguration;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.spi.ConnectionFactories;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.core.DatabaseClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
import java.util.Objects;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Tag("push-quality-postgres")
class PostgresPushSemanticInferenceManifestTest {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"))
        .withDatabaseName("qa_inference_manifest").withUsername("qa").withPassword("qa");
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID RUN = UUID.randomUUID();
    private static final UUID BATCH = UUID.randomUUID();
    private static final UUID OLD_ATTEMPT = UUID.randomUUID();
    private static PostgresPushSemanticLlmExchangeAdapter adapter;
    private static DatabaseClient database;

    @BeforeAll
    static void prepare() throws Exception {
        POSTGRES.start();
        try (var connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
             var statement = connection.createStatement();
             var resource = Objects.requireNonNull(PostgresPushSemanticInferenceManifestTest.class.getResourceAsStream(
                 "/db/migration/V776__Record_resolved_semantic_inference_manifest.sql"))) {
            statement.execute("""
                CREATE TABLE push_semantic_stage_attempts (
                    id UUID PRIMARY KEY, project_id UUID NOT NULL, run_id UUID NOT NULL,
                    semantic_batch_id UUID NOT NULL, semantic_task_type TEXT NOT NULL,
                    semantic_execution_id UUID NOT NULL, UNIQUE(project_id,run_id,id)
                );
                CREATE TABLE push_semantic_llm_exchanges (
                    attempt_id UUID PRIMARY KEY, project_id UUID NOT NULL, run_id UUID NOT NULL,
                    semantic_batch_id UUID NOT NULL, semantic_task_type TEXT NOT NULL,
                    provider_name TEXT, model_name TEXT NOT NULL, prompt_version TEXT NOT NULL,
                    request_text TEXT NOT NULL, response_text TEXT, unavailable_reason TEXT,
                    token_usage_confirmed BOOLEAN NOT NULL DEFAULT FALSE, input_tokens INTEGER,
                    output_tokens INTEGER, input_processing_nanos BIGINT, output_processing_nanos BIGINT,
                    provider_total_duration_nanos BIGINT, provider_load_duration_nanos BIGINT
                );
                """);
            statement.execute("""
                INSERT INTO push_semantic_llm_exchanges(attempt_id, project_id, run_id, semantic_batch_id,
                    semantic_task_type, model_name, prompt_version, request_text, response_text)
                VALUES ('%s', '%s', '%s', '%s', 'CONFIGURABLE_EVALUATOR_EXECUTE', 'gpt-oss:20b',
                    'prompt-v1', 'historical visible prompt', '{}')
                """.formatted(OLD_ATTEMPT, PROJECT, RUN, BATCH));
            statement.execute(new String(resource.readAllBytes(), StandardCharsets.UTF_8));
            statement.execute("CREATE EXTENSION IF NOT EXISTS pgcrypto");
            try (var transportMigration = Objects.requireNonNull(PostgresPushSemanticInferenceManifestTest.class.getResourceAsStream(
                "/db/migration/V790__Record_exact_semantic_transport_snapshot.sql"))) {
                statement.execute(new String(transportMigration.readAllBytes(), StandardCharsets.UTF_8));
            }
            try (var cacheMigration = Objects.requireNonNull(PostgresPushSemanticInferenceManifestTest.class.getResourceAsStream(
                "/db/migration/V791__Persist_push_semantic_cache_call_lineage.sql"))) {
                statement.execute(new String(cacheMigration.readAllBytes(), StandardCharsets.UTF_8));
            }
            statement.execute("""
                CREATE ROLE settings_reader NOLOGIN;
                GRANT SELECT(project_id,run_id,semantic_batch_id,attempt_id,semantic_task_type,model_name,
                    inference_manifest,inference_manifest_digest,transport_snapshot,transport_snapshot_digest)
                    ON push_semantic_llm_exchanges TO settings_reader;
                """);
            try (var runtimeMigration = Objects.requireNonNull(PostgresPushSemanticInferenceManifestTest.class.getResourceAsStream(
                "/db/migration/V792__Record_semantic_runtime_contract_receipt.sql"))) {
                statement.execute(new String(runtimeMigration.readAllBytes(), StandardCharsets.UTF_8));
                statement.execute("GRANT SELECT(runtime_contract_receipt) ON push_semantic_llm_exchanges TO settings_reader");
            }
            try (var guardMigration = Objects.requireNonNull(PostgresPushSemanticInferenceManifestTest.class.getResourceAsStream(
                "/db/migration/V808__Persist_guarded_semantic_response_receipt.sql"))) {
                statement.execute(new String(guardMigration.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        database = DatabaseClient.create(ConnectionFactories.get("r2dbc:postgresql://" + POSTGRES.getUsername()
            + ":" + POSTGRES.getPassword() + "@" + POSTGRES.getHost() + ":" + POSTGRES.getFirstMappedPort()
            + "/" + POSTGRES.getDatabaseName()));
        adapter = new PostgresPushSemanticLlmExchangeAdapter(database, new ObjectMapper());
    }

    @AfterAll
    static void stop() { POSTGRES.stop(); }

    @Test
    void roundTripsExactNonDefaultOptionsAndRejectsIdempotentOverwrite() {
        var original = exchange(UUID.randomUUID(), new ModelConfiguration(new BigDecimal("0.35"), 1280));
        adapter.record(original).block();
        adapter.record(original).block();
        assertThat(adapter.find(PROJECT, RUN, BATCH, original.attemptId()).block()).isEqualTo(original);
        assertThatThrownBy(() -> adapter.record(exchange(original.attemptId(), ModelConfiguration.DEFAULT)).block())
            .hasMessageContaining("idempotency mismatch");
        assertThat(adapter.find(PROJECT, RUN, BATCH, original.attemptId()).block()).isEqualTo(original);
    }

    @Test
    void migrationDoesNotInventHistoricalOptions() {
        var stored = adapter.find(PROJECT, RUN, BATCH, OLD_ATTEMPT).block();
        assertThat(stored).isNotNull();
        assertThat(stored.inferenceManifest()).isNull();
        assertThat(stored.transportSnapshot()).isNull();
        assertThat(stored.requestText()).isEqualTo("historical visible prompt");
        var settings = adapter.findSettings(PROJECT, RUN, BATCH, OLD_ATTEMPT).block();
        assertThat(settings).isNotNull();
        assertThat(settings.inference()).isNull();
        assertThat(settings.transport()).isNull();
    }

    @Test
    void exactScopeIsRequiredBeforeSnapshotRead() {
        var original = exchange(UUID.randomUUID(), ModelConfiguration.DEFAULT);
        adapter.record(original).block();
        assertThat(adapter.find(UUID.randomUUID(), RUN, BATCH, original.attemptId()).block()).isNull();
        assertThat(adapter.find(PROJECT, UUID.randomUUID(), BATCH, original.attemptId()).block()).isNull();
        assertThat(adapter.find(PROJECT, RUN, UUID.randomUUID(), original.attemptId()).block()).isNull();
        assertThat(adapter.findSettings(UUID.randomUUID(), RUN, BATCH, original.attemptId()).block()).isNull();
        assertThat(adapter.findSettings(PROJECT, UUID.randomUUID(), BATCH, original.attemptId()).block()).isNull();
        assertThat(adapter.findSettings(PROJECT, RUN, UUID.randomUUID(), original.attemptId()).block()).isNull();
        assertThat(adapter.findSettings(PROJECT, RUN, BATCH, UUID.randomUUID()).block()).isNull();
    }

    @Test
    void databaseRejectsPartialOrMismatchedManifestIdentity() {
        var original = exchange(UUID.randomUUID(), ModelConfiguration.DEFAULT);
        adapter.record(original).block();
        assertThatThrownBy(() -> database.sql("""
            UPDATE push_semantic_llm_exchanges SET inference_manifest_digest = :digest WHERE attempt_id = :attempt
            """).bind("digest", "0".repeat(64)).bind("attempt", original.attemptId()).fetch().rowsUpdated().block())
            .hasMessageContaining("ck_push_semantic_exchange_inference_manifest");
        assertThatThrownBy(() -> database.sql("""
            UPDATE push_semantic_llm_exchanges SET inference_manifest = NULL WHERE attempt_id = :attempt
            """).bind("attempt", original.attemptId()).fetch().rowsUpdated().block())
            .hasMessageContaining("ck_push_semantic_exchange_inference_manifest");
    }

    @Test
    void roundTripsExactTransportAndRejectsOverwriteOrCorruption() {
        var attempt = UUID.randomUUID();
        var snapshot = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "transport-v1", 1_000_000_001L, 10_000, 262_144, null);
        var original = exchange(attempt, ModelConfiguration.DEFAULT, snapshot);
        adapter.record(original).block();
        adapter.record(original).block();
        assertThat(adapter.find(PROJECT, RUN, BATCH, attempt).block()).isEqualTo(original);
        var changed = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "transport-v1", 1_000_000_002L, 10_000, 262_144, null);
        assertThatThrownBy(() -> adapter.record(exchange(attempt, ModelConfiguration.DEFAULT, changed)).block())
            .hasMessageContaining("idempotency mismatch");
        for (var mutation : java.util.List.of(
            "transport_snapshot_digest = repeat('0', 64)",
            "transport_snapshot = NULL",
            "transport_snapshot = transport_snapshot - 'responseTimeoutNanos'",
            "transport_snapshot = transport_snapshot || '{\"endpoint\":\"not-allowed\"}'::jsonb",
            "transport_snapshot = jsonb_set(transport_snapshot, '{responseTimeoutNanos}', '0'::jsonb)",
            "transport_snapshot = jsonb_set(transport_snapshot, '{connectTimeoutMillis}', '-1'::jsonb)",
            "transport_snapshot = jsonb_set(transport_snapshot, '{maxResponseBytes}', '2147483648'::jsonb)")) {
            assertThatThrownBy(() -> database.sql("UPDATE push_semantic_llm_exchanges SET " + mutation
                + " WHERE attempt_id = :attempt").bind("attempt", attempt).fetch().rowsUpdated().block())
                .hasMessageContaining("ck_push_semantic_exchange_transport_snapshot");
        }
        assertThat(adapter.find(PROJECT, RUN, BATCH, attempt).block()).isEqualTo(original);
    }

    @Test
    void settingsReadNeedsNoPermissionToReadPromptOrResponseColumns() {
        var transport = new PushSemanticTransportSnapshot(PushSemanticTransportSnapshot.VERSION,
            "transport-v1", 1_000_000_000L, 1000, 262144, null);
        var original = exchange(UUID.randomUUID(), ModelConfiguration.DEFAULT, transport);
        adapter.record(original).block();
        var tx = org.springframework.transaction.reactive.TransactionalOperator.create(
            new org.springframework.r2dbc.connection.R2dbcTransactionManager(database.getConnectionFactory()));
        var settings = tx.execute(status -> database.sql("SET LOCAL ROLE settings_reader").fetch().rowsUpdated()
            .then(adapter.findSettings(PROJECT, RUN, BATCH, original.attemptId()))).single().block();
        assertThat(settings.inference()).isEqualTo(original.inferenceManifest());
        assertThat(settings.transport()).isEqualTo(transport);
        assertThat(settings.toString()).doesNotContain("synthetic visible prompt", "responseText", "requestText");
        assertThatThrownBy(() -> tx.execute(status -> database.sql("SET LOCAL ROLE settings_reader").fetch().rowsUpdated()
            .then(adapter.find(PROJECT, RUN, BATCH, original.attemptId()))).single().block())
            .hasMessageContaining("permission denied");
    }

    @Test
    void persistsCacheLineageIdempotentlyAndResolvesOriginalPhysicalSettings() {
        UUID source = UUID.randomUUID(), target = UUID.randomUUID();
        seedStage(source, PROJECT);
        seedStage(target, PROJECT);
        var original = exchange(source, ModelConfiguration.DEFAULT);
        adapter.record(original).block();
        var reuse = new com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.CacheReuse(
            PROJECT, RUN, BATCH, target, source, source, "a".repeat(64));
        adapter.recordCacheReuse(reuse).block();
        adapter.recordCacheReuse(reuse).block();
        var resolved = adapter.findCacheSourceSettings(PROJECT, RUN, BATCH, target).block();
        assertThat(resolved.attemptId()).isEqualTo(source);
        assertThat(resolved.inference()).isEqualTo(original.inferenceManifest());
        assertThat(adapter.findSettings(PROJECT, RUN, BATCH, target).block()).isNull();
        assertThatThrownBy(() -> adapter.record(exchange(target, ModelConfiguration.DEFAULT)).block())
            .hasMessageContaining("Cached attempt cannot acquire a physical exchange");
        assertThat(adapter.findCacheSourceSettings(UUID.randomUUID(), RUN, BATCH, target).block()).isNull();
        assertThat(adapter.findCacheSourceSettings(PROJECT, UUID.randomUUID(), BATCH, target).block()).isNull();
        assertThat(adapter.findCacheSourceSettings(PROJECT, RUN, UUID.randomUUID(), target).block()).isNull();
        assertThatThrownBy(() -> adapter.recordCacheReuse(new com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.CacheReuse(
            PROJECT, RUN, BATCH, target, source, source, "b".repeat(64))).block())
            .hasMessageContaining("persistence mismatch");
        assertThatThrownBy(() -> database.sql("DELETE FROM push_semantic_cache_call_lineage WHERE attempt_id=:id")
            .bind("id", target).fetch().rowsUpdated().block()).hasMessageContaining("immutable");
    }

    @Test
    void cacheLineageRejectsForeignSourceAndMissingPhysicalExchange() {
        UUID source = UUID.randomUUID(), target = UUID.randomUUID();
        seedStage(source, UUID.randomUUID());
        seedStage(target, PROJECT);
        assertThatThrownBy(() -> adapter.recordCacheReuse(new com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.CacheReuse(
            PROJECT, RUN, BATCH, target, source, source, "a".repeat(64))).block())
            .hasMessageContaining("persistence mismatch");
        UUID missingPhysical = UUID.randomUUID();
        seedStage(missingPhysical, PROJECT);
        assertThatThrownBy(() -> adapter.recordCacheReuse(new com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.CacheReuse(
            PROJECT, RUN, BATCH, target, missingPhysical, missingPhysical, "a".repeat(64))).block())
            .hasMessageContaining("Invalid semantic cache lineage scope");
    }

    @Test
    void concurrentCacheAndPhysicalWritesCannotBothWin() {
        UUID source = UUID.randomUUID();
        seedStage(source, PROJECT);
        adapter.record(exchange(source, ModelConfiguration.DEFAULT)).block();
        for (int i = 0; i < 3; i++) {
            UUID target = UUID.randomUUID();
            seedStage(target, PROJECT);
            var reuse = new com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.CacheReuse(
                PROJECT, RUN, BATCH, target, source, source, "a".repeat(64));
            var outcomes = reactor.core.publisher.Mono.zip(
                adapter.record(exchange(target, ModelConfiguration.DEFAULT)).materialize(),
                adapter.recordCacheReuse(reuse).materialize()).block();
            assertThat(java.util.List.of(outcomes.getT1(), outcomes.getT2()).stream()
                .filter(reactor.core.publisher.Signal::isOnComplete).count()).isEqualTo(1);
            Long count = database.sql("""
                SELECT (SELECT count(*) FROM push_semantic_llm_exchanges WHERE attempt_id=:id)
                    + (SELECT count(*) FROM push_semantic_cache_call_lineage WHERE attempt_id=:id) AS total
                """).bind("id", target).map((row, metadata) -> row.get("total", Long.class)).one().block();
            assertThat(count).isEqualTo(1L);
        }
    }

    @Test
    void cacheLineageRetainsOriginalRunAndBatchAcrossRuns() {
        UUID source=UUID.randomUUID(),target=UUID.randomUUID(),targetRun=UUID.randomUUID(),targetBatch=UUID.randomUUID();
        seedStage(source,PROJECT);
        seedStage(target,PROJECT,targetRun,targetBatch);
        adapter.record(exchange(source,ModelConfiguration.DEFAULT)).block();
        adapter.recordCacheReuse(new com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.CacheReuse(
            PROJECT,targetRun,targetBatch,target,source,source,"a".repeat(64))).block();
        var found=adapter.findCacheSourceSettings(PROJECT,targetRun,targetBatch,target).block();
        assertThat(found).isNotNull();
        assertThat(found.runId()).isEqualTo(RUN);
        assertThat(found.semanticBatchId()).isEqualTo(BATCH);
        assertThat(found.attemptId()).isEqualTo(source);
        assertThat(adapter.findSettings(PROJECT,targetRun,targetBatch,target).block()).isNull();
        assertThat(adapter.findCacheSourceSettings(PROJECT,RUN,BATCH,target).block()).isNull();
    }

    private static void seedStage(UUID attempt, UUID project) {
        seedStage(attempt,project,RUN,BATCH);
    }

    @Test
    void runtimeReceiptRoundTripsWithoutInventingHistoricalValues() {
        UUID attempt=UUID.randomUUID();seedStage(attempt,PROJECT);
        var receipt=new com.svedentsov.qa.pushquality.application.PushSemanticRuntimeContractReceipt(
            com.svedentsov.qa.pushquality.application.PushSemanticRuntimeContractReceipt.VERSION,java.util.Map.of(
                "rubricVersion","rubric-1","rubricDigest","a".repeat(64),"outputContractVersion","output-1",
                "effectiveOutputSchemaDigest","b".repeat(64),"securityPolicyDigest","c".repeat(64),
                "envelopeVersion","envelope-1","evidenceCanonicalizerVersion","canonicalizer-1"),null);
        var value=exchange(attempt,ModelConfiguration.DEFAULT);
        var enriched=new Exchange(value.attemptId(),value.projectId(),value.runId(),value.semanticBatchId(),value.taskType(),
            value.providerName(),value.modelName(),value.promptVersion(),value.requestText(),value.responseText(),value.unavailableReason(),
            value.tokenUsageConfirmed(),value.inputTokens(),value.outputTokens(),value.inputProcessingNanos(),value.outputProcessingNanos(),
            value.providerTotalDurationNanos(),value.providerLoadDurationNanos(),value.inferenceManifest(),value.transportSnapshot(),receipt,null);
        adapter.record(enriched).block();adapter.record(enriched).block();
        assertThat(adapter.find(PROJECT,RUN,BATCH,attempt).block().runtimeReceipt()).isEqualTo(receipt);
        assertThat(adapter.findSettings(PROJECT,RUN,BATCH,attempt).block().runtimeReceipt()).isEqualTo(receipt);
        assertThat(adapter.find(PROJECT,RUN,BATCH,OLD_ATTEMPT).block().runtimeReceipt()).isNull();
        assertThat(adapter.findSettings(PROJECT,RUN,BATCH,OLD_ATTEMPT).block().runtimeReceipt()).isNull();
        UUID target=UUID.randomUUID(),targetRun=UUID.randomUUID(),targetBatch=UUID.randomUUID();
        seedStage(target,PROJECT,targetRun,targetBatch);
        adapter.recordCacheReuse(new com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort.CacheReuse(
            PROJECT,targetRun,targetBatch,target,attempt,attempt,"a".repeat(64))).block();
        assertThat(adapter.findCacheSourceSettings(PROJECT,targetRun,targetBatch,target).block().runtimeReceipt()).isEqualTo(receipt);
        assertThatThrownBy(()->adapter.record(value).block()).hasMessageContaining("idempotency mismatch");
    }

    @Test
    void guardedResponseRoundTripsWithoutBackfillAndRejectsConcurrentChangedReceipt() {
        var attempt = UUID.randomUUID();
        var first = guardedExchange(attempt, false);
        var second = guardedExchange(attempt, true);
        var outcomes = reactor.core.publisher.Mono.zip(adapter.record(first).materialize(), adapter.record(second).materialize()).block();
        var signals = java.util.List.of(outcomes.getT1(), outcomes.getT2());
        assertThat(signals.stream().filter(reactor.core.publisher.Signal::isOnComplete).count()).isEqualTo(1);
        assertThat(signals.stream().filter(reactor.core.publisher.Signal::isOnError).findFirst().orElseThrow().getThrowable())
            .hasMessageContaining("idempotency mismatch");
        var stored = adapter.find(PROJECT, RUN, BATCH, attempt).block();
        assertThat(stored).isIn(first, second);
        adapter.record(stored).block();
        assertThat(adapter.find(PROJECT, RUN, BATCH, OLD_ATTEMPT).block().guardedResponseReceipt()).isNull();
        var unknown = new Exchange(stored.attemptId(), PROJECT, RUN, BATCH, stored.taskType(), stored.providerName(), stored.modelName(),
            stored.promptVersion(), stored.requestText(), stored.responseText(), null, false, null, null, null, null, null, null,
            null, null, null, null);
        assertThatThrownBy(() -> adapter.record(unknown).block()).hasMessageContaining("idempotency mismatch");
        assertThat(adapter.find(UUID.randomUUID(), RUN, BATCH, attempt).block()).isNull();
    }

    @Test
    void guardedResponseSqlRejectsMissingShapeHashesAndSourceBinding() throws Exception {
        var value = guardedExchange(UUID.randomUUID(), true);
        String json = new ObjectMapper().writeValueAsString(value.guardedResponseReceipt());
        for (String mutation : java.util.List.of(
            "'{}'::jsonb", "'null'::jsonb", "'[]'::jsonb", "CAST(:receipt AS jsonb) - 'providerReasoningDiscarded'",
            "CAST(:receipt AS jsonb) || '{\"providerReasoningDiscarded\":null}'::jsonb",
            "CAST(:receipt AS jsonb) || '{\"inputTokens\":-1}'::jsonb",
            "CAST(:receipt AS jsonb) || '{\"inputTokens\":\"12\"}'::jsonb",
            "CAST(:receipt AS jsonb) || '{\"inputTokens\":2147483648}'::jsonb",
            "CAST(:receipt AS jsonb) || '{\"outputTokens\":1.1}'::jsonb",
            "CAST(:receipt AS jsonb) || '{\"totalDurationNanos\":9223372036854775808}'::jsonb",
            "CAST(:receipt AS jsonb) || '{\"source\":\"forbidden\"}'::jsonb",
            "CAST(:receipt AS jsonb) || jsonb_build_object('digest',repeat('0',64))",
            "CAST(:receipt AS jsonb) || jsonb_build_object('providerOutputDigest',repeat('0',64))")) {
            // Bind only where present; constants exercise JSON null/array/object independently.
            var sql = database.sql("""
                INSERT INTO push_semantic_llm_exchanges(attempt_id,project_id,run_id,semantic_batch_id,semantic_task_type,
                    model_name,prompt_version,request_text,response_text,guarded_response_receipt)
                VALUES(:id,:project,:run,:batch,'CONFIGURABLE_EVALUATOR_EXECUTE','model','prompt','request',:response,
                """ + mutation + ")").bind("id", UUID.randomUUID()).bind("project", PROJECT).bind("run", RUN).bind("batch", BATCH)
                .bind("response", value.responseText());
            if (mutation.contains(":receipt")) sql = sql.bind("receipt", json);
            var statement = sql;
            assertThatThrownBy(() -> statement.fetch().rowsUpdated().block()).hasMessageContaining("ck_push_semantic_guarded_response_receipt");
        }
        for (String response : java.util.List.of("{}", value.responseText() + " ")) {
            assertThatThrownBy(() -> database.sql("""
                INSERT INTO push_semantic_llm_exchanges(attempt_id,project_id,run_id,semantic_batch_id,semantic_task_type,
                    model_name,prompt_version,request_text,response_text,guarded_response_receipt)
                VALUES(:id,:project,:run,:batch,'CONFIGURABLE_EVALUATOR_EXECUTE','model','prompt','request',:response,CAST(:receipt AS jsonb))
                """).bind("id", UUID.randomUUID()).bind("project", PROJECT).bind("run", RUN).bind("batch", BATCH)
                .bind("response", response).bind("receipt", json).fetch().rowsUpdated().block())
                .hasMessageContaining("ck_push_semantic_guarded_response_receipt");
        }
    }

    @Test
    void guardedResponseSqlBindsConfirmedCountsAndAvailableDuration() throws Exception {
        var value = guardedExchange(UUID.randomUUID(), false);
        String receipt = new ObjectMapper().writeValueAsString(value.guardedResponseReceipt());
        for (String telemetry : java.util.List.of("true,13,7,100", "true,12,8,100", "true,12,7,101", "true,NULL,7,100")) {
            assertThatThrownBy(() -> insertGuardedTelemetry(value.responseText(), receipt, telemetry))
                .hasMessageContaining("ck_push_semantic_guarded_response_receipt");
        }
        insertGuardedTelemetry(value.responseText(), receipt, "true,12,7,100");
        insertGuardedTelemetry(value.responseText(), receipt, "true,12,7,NULL");
        insertGuardedTelemetry(value.responseText(), receipt, "false,NULL,NULL,NULL");
    }

    private static void insertGuardedTelemetry(String response, String receipt, String telemetry) {
        database.sql("""
            INSERT INTO push_semantic_llm_exchanges(attempt_id,project_id,run_id,semantic_batch_id,semantic_task_type,
                model_name,prompt_version,request_text,response_text,guarded_response_receipt,
                token_usage_confirmed,input_tokens,output_tokens,provider_total_duration_nanos)
            VALUES(:id,:project,:run,:batch,'CONFIGURABLE_EVALUATOR_EXECUTE','model','prompt','request',:response,
                CAST(:receipt AS jsonb),
            """ + telemetry + ")").bind("id", UUID.randomUUID()).bind("project", PROJECT).bind("run", RUN).bind("batch", BATCH)
            .bind("response", response).bind("receipt", receipt).fetch().rowsUpdated().block();
    }

    private static Exchange guardedExchange(UUID attempt, boolean discarded) {
        var guarded = com.svedentsov.qa.pushquality.application.PushSemanticGuardedReceiptFixture.guarded(discarded);
        return new Exchange(attempt, PROJECT, RUN, BATCH, guarded.taskType().name(), "Ollama", "gpt-oss:20b", "prompt-v1",
            "synthetic request", guarded.structuredOutput(), null, false, null, null, null, null, null, null, null, null, null,
            com.svedentsov.qa.pushquality.application.PushSemanticGuardedResponseReceipt.capture(guarded));
    }

    @Test
    void guardedResponseReaderRejectsCorruptPersistedMetadataWithoutSynthesizingValues() {
        var value = guardedExchange(UUID.randomUUID(), true);
        adapter.record(value).block();
        var tx = org.springframework.transaction.reactive.TransactionalOperator.create(
            new org.springframework.r2dbc.connection.R2dbcTransactionManager(database.getConnectionFactory()));
        for (String mutation : java.util.List.of(
            "guarded_response_receipt - 'providerReasoningDiscarded'",
            "guarded_response_receipt || '{\"inputTokens\":\"12\"}'::jsonb",
            "guarded_response_receipt || '{\"providerReasoningDiscarded\":false}'::jsonb")) {
            // Deliberately corrupted historical storage inside a rolled-back test
            // transaction exercises the reader independently of the SQL CHECK.
            assertThatThrownBy(() -> tx.execute(status -> database.sql(
                "ALTER TABLE push_semantic_llm_exchanges DROP CONSTRAINT ck_push_semantic_guarded_response_receipt")
                .fetch().rowsUpdated().then(database.sql("UPDATE push_semantic_llm_exchanges SET guarded_response_receipt = "
                    + mutation + " WHERE attempt_id=:id").bind("id", value.attemptId()).fetch().rowsUpdated())
                .then(adapter.find(PROJECT, RUN, BATCH, value.attemptId()))).collectList().block())
                .hasMessageContaining("Invalid stored guarded response receipt");
            assertThat(adapter.find(PROJECT, RUN, BATCH, value.attemptId()).block()).isEqualTo(value);
        }
    }

    private static void seedStage(UUID attempt, UUID project, UUID run, UUID batch) {
        database.sql("""
            INSERT INTO push_semantic_stage_attempts(id,project_id,run_id,semantic_batch_id,semantic_task_type,semantic_execution_id)
            VALUES(:id,:project,:run,:batch,'CONFIGURABLE_EVALUATOR_EXECUTE',:id)
            """).bind("id", attempt).bind("project", project).bind("run", run).bind("batch", batch)
            .fetch().rowsUpdated().block();
    }

    private static Exchange exchange(UUID attempt, ModelConfiguration model) {
        return exchange(attempt, model, null);
    }

    private static Exchange exchange(UUID attempt, ModelConfiguration model, PushSemanticTransportSnapshot transport) {
        var manifest = PushSemanticResolvedInferenceManifest.resolve(SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE, model);
        return new Exchange(attempt, PROJECT, RUN, BATCH, manifest.taskType().name(), "Ollama",
            manifest.modelName(), "prompt-v1", "synthetic visible prompt", "{}", null,
            false, null, null, null, null, null, null, manifest, transport, null, null);
    }
}
