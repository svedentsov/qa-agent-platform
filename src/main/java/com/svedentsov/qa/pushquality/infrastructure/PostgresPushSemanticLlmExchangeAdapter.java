package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticLlmExchangePort;
import com.svedentsov.qa.pushquality.application.PushSemanticLlmSettingsPort;
import com.svedentsov.qa.pushquality.application.PushSemanticResolvedInferenceManifest.Manifest;
import com.svedentsov.qa.pushquality.application.PushSemanticTransportSnapshot;
import com.svedentsov.qa.pushquality.application.PushSemanticRuntimeContractReceipt;
import com.svedentsov.qa.pushquality.application.PushSemanticGuardedResponseReceipt;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.Objects;
import java.util.UUID;

/**
 * Append-only storage for the user-visible portion of a semantic LLM call.
 */
@Repository
public class PostgresPushSemanticLlmExchangeAdapter
    implements PushSemanticLlmExchangePort, PushSemanticLlmSettingsPort {

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;

    public PostgresPushSemanticLlmExchangeAdapter(DatabaseClient database, ObjectMapper objectMapper) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
    }

    @Override
    public Mono<Void> record(Exchange exchange) {
        Objects.requireNonNull(exchange, "exchange");
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_semantic_llm_exchanges (
                    attempt_id, project_id, run_id, semantic_batch_id,
                    semantic_task_type, provider_name, model_name,
                    prompt_version,
                    request_text, response_text, unavailable_reason,
                    token_usage_confirmed, input_tokens, output_tokens,
                    input_processing_nanos, output_processing_nanos,
                    provider_total_duration_nanos,
                    provider_load_duration_nanos,
                    inference_manifest, inference_manifest_digest,
                    transport_snapshot, transport_snapshot_digest, runtime_contract_receipt, guarded_response_receipt
                ) VALUES (
                    :attemptId, :projectId, :runId, :semanticBatchId,
                    :taskType, :providerName, :modelName, :promptVersion,
                    :requestText, :responseText, :unavailableReason,
                    :tokenUsageConfirmed, :inputTokens, :outputTokens,
                    :inputProcessingNanos, :outputProcessingNanos,
                    :providerTotalDurationNanos,
                    :providerLoadDurationNanos,
                    CAST(:inferenceManifest AS jsonb), :inferenceManifestDigest,
                    CAST(:transportSnapshot AS jsonb), :transportSnapshotDigest, CAST(:runtimeReceipt AS jsonb),
                    CAST(:guardedResponseReceipt AS jsonb)
                )
                ON CONFLICT (attempt_id) DO NOTHING
                """)
            .bind("attemptId", exchange.attemptId())
            .bind("projectId", exchange.projectId())
            .bind("runId", exchange.runId())
            .bind("semanticBatchId", exchange.semanticBatchId())
            .bind("taskType", exchange.taskType())
            .bind("modelName", exchange.modelName())
            .bind("promptVersion", exchange.promptVersion())
            .bind("requestText", exchange.requestText())
            .bind(
                "tokenUsageConfirmed",
                exchange.tokenUsageConfirmed()
            );
        statement = exchange.inputTokens() == null
            ? statement.bindNull("inputTokens", Integer.class)
            : statement.bind("inputTokens", exchange.inputTokens());
        statement = exchange.runtimeReceipt() == null ? statement.bindNull("runtimeReceipt",String.class)
            : statement.bind("runtimeReceipt",encode(exchange.runtimeReceipt()));
        statement = exchange.guardedResponseReceipt() == null ? statement.bindNull("guardedResponseReceipt", String.class)
            : statement.bind("guardedResponseReceipt", encode(exchange.guardedResponseReceipt()));
        statement = exchange.inferenceManifest() == null
            ? statement.bindNull("inferenceManifest", String.class)
                .bindNull("inferenceManifestDigest", String.class)
            : statement.bind("inferenceManifest", encode(exchange.inferenceManifest()))
                .bind("inferenceManifestDigest", exchange.inferenceManifest().manifestDigest());
        statement = exchange.outputTokens() == null
            ? statement.bindNull("outputTokens", Integer.class)
            : statement.bind("outputTokens", exchange.outputTokens());
        statement = exchange.transportSnapshot() == null
            ? statement.bindNull("transportSnapshot", String.class)
                .bindNull("transportSnapshotDigest", String.class)
            : statement.bind("transportSnapshot", encode(exchange.transportSnapshot()))
                .bind("transportSnapshotDigest", exchange.transportSnapshot().snapshotDigest());
        statement = exchange.providerName() == null
            ? statement.bindNull("providerName", String.class)
            : statement.bind("providerName", exchange.providerName());
        statement = exchange.responseText() == null
            ? statement.bindNull("responseText", String.class)
            : statement.bind("responseText", exchange.responseText());
        statement = exchange.unavailableReason() == null
            ? statement.bindNull("unavailableReason", String.class)
            : statement.bind(
            "unavailableReason",
            exchange.unavailableReason()
        );
        statement = exchange.inputProcessingNanos() == null
            ? statement.bindNull("inputProcessingNanos", Long.class)
            : statement.bind(
            "inputProcessingNanos",
            exchange.inputProcessingNanos()
        );
        statement = exchange.outputProcessingNanos() == null
            ? statement.bindNull("outputProcessingNanos", Long.class)
            : statement.bind(
            "outputProcessingNanos",
            exchange.outputProcessingNanos()
        );
        statement = exchange.providerTotalDurationNanos() == null
            ? statement.bindNull("providerTotalDurationNanos", Long.class)
            : statement.bind(
            "providerTotalDurationNanos",
            exchange.providerTotalDurationNanos()
        );
        statement = exchange.providerLoadDurationNanos() == null
            ? statement.bindNull("providerLoadDurationNanos", Long.class)
            : statement.bind(
            "providerLoadDurationNanos",
            exchange.providerLoadDurationNanos()
        );
        return statement.fetch().rowsUpdated()
            .flatMap(ignored -> find(
                exchange.projectId(),
                exchange.runId(),
                exchange.semanticBatchId(),
                exchange.attemptId()
            )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "semantic LLM exchange persistence failed"
                )))
                .flatMap(stored -> stored.equals(exchange)
                    ? Mono.<Void>empty()
                    : Mono.error(new IllegalStateException(
                        "semantic LLM exchange idempotency mismatch"
                    ))));
    }

    @Override
    public Mono<Void> recordCacheReuse(CacheReuse reuse) {
        Objects.requireNonNull(reuse);
        return cacheReuseSql("""
            INSERT INTO public.push_semantic_cache_call_lineage(attempt_id,project_id,run_id,semantic_batch_id,
                source_attempt_id,source_execution_id,source_run_id,source_batch_id,evaluation_fingerprint)
            SELECT :attempt,:project,:run,:batch,:sourceAttempt,:sourceExecution,source.run_id,
                source.semantic_batch_id,:fingerprint
              FROM public.push_semantic_stage_attempts source
             WHERE source.id=:sourceAttempt AND source.project_id=:project
                AND source.semantic_execution_id=:sourceExecution
            ON CONFLICT(attempt_id) DO NOTHING
            """, reuse).fetch().rowsUpdated().then(Mono.defer(() -> cacheReuseSql("""
            SELECT count(*) AS matches FROM public.push_semantic_cache_call_lineage
             WHERE attempt_id=:attempt AND project_id=:project AND run_id=:run AND semantic_batch_id=:batch
                AND source_attempt_id=:sourceAttempt AND source_execution_id=:sourceExecution
                AND evaluation_fingerprint=:fingerprint
            """, reuse).map((row, metadata) -> row.get("matches", Long.class)).one()
            .filter(count -> count == 1L)
            .switchIfEmpty(Mono.error(new IllegalStateException("Semantic cache lineage persistence mismatch")))
            .then()));
    }

    private DatabaseClient.GenericExecuteSpec cacheReuseSql(String sql, CacheReuse reuse) {
        return database.sql(sql).bind("attempt", reuse.attemptId()).bind("project", reuse.projectId())
            .bind("run", reuse.runId()).bind("batch", reuse.semanticBatchId())
            .bind("sourceAttempt", reuse.sourceAttemptId()).bind("sourceExecution", reuse.sourceExecutionId())
            .bind("fingerprint", reuse.evaluationFingerprint());
    }

    @Override
    public Mono<Exchange> find(
        UUID projectId,
        UUID runId,
        UUID semanticBatchId,
        UUID attemptId
    ) {
        return database.sql("""
                SELECT attempt_id, project_id, run_id, semantic_batch_id,
                       semantic_task_type, provider_name, model_name,
                       prompt_version,
                       request_text, response_text, unavailable_reason,
                       token_usage_confirmed, input_tokens, output_tokens,
                       input_processing_nanos, output_processing_nanos,
                       provider_total_duration_nanos,
                       provider_load_duration_nanos,
                       inference_manifest::text AS inference_manifest,
                       inference_manifest_digest,
                       transport_snapshot::text AS transport_snapshot,
                       transport_snapshot_digest, runtime_contract_receipt::text AS runtime_contract_receipt,
                       guarded_response_receipt::text AS guarded_response_receipt
                  FROM push_semantic_llm_exchanges
                 WHERE project_id = :projectId
                   AND run_id = :runId
                   AND semantic_batch_id = :semanticBatchId
                   AND attempt_id = :attemptId
                """)
            .bind("projectId", Objects.requireNonNull(
                projectId, "projectId"))
            .bind("runId", Objects.requireNonNull(runId, "runId"))
            .bind("semanticBatchId", Objects.requireNonNull(
                semanticBatchId, "semanticBatchId"))
            .bind("attemptId", Objects.requireNonNull(
                attemptId, "attemptId"))
            .map((row, ignored) -> new Exchange(
                row.get("attempt_id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("run_id", UUID.class),
                row.get("semantic_batch_id", UUID.class),
                row.get("semantic_task_type", String.class),
                row.get("provider_name", String.class),
                row.get("model_name", String.class),
                row.get("prompt_version", String.class),
                row.get("request_text", String.class),
                row.get("response_text", String.class),
                row.get("unavailable_reason", String.class),
                Boolean.TRUE.equals(row.get(
                    "token_usage_confirmed",
                    Boolean.class
                )),
                row.get("input_tokens", Integer.class),
                row.get("output_tokens", Integer.class),
                row.get("input_processing_nanos", Long.class),
                row.get("output_processing_nanos", Long.class),
                row.get("provider_total_duration_nanos", Long.class),
                row.get("provider_load_duration_nanos", Long.class),
                decode(row.get("inference_manifest", String.class),
                    row.get("inference_manifest_digest", String.class)),
                decodeTransport(row.get("transport_snapshot", String.class),
                    row.get("transport_snapshot_digest", String.class)),
                decodeRuntimeReceipt(row.get("runtime_contract_receipt",String.class)),
                decodeGuardedResponseReceipt(row.get("guarded_response_receipt", String.class))
            ))
            .one();
    }

    @Override
    public Mono<Settings> findSettings(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId) {
        return database.sql("""
            SELECT project_id, run_id, semantic_batch_id, attempt_id, semantic_task_type, model_name,
                inference_manifest::text AS inference_manifest, inference_manifest_digest,
                transport_snapshot::text AS transport_snapshot, transport_snapshot_digest,
                runtime_contract_receipt::text AS runtime_contract_receipt
              FROM push_semantic_llm_exchanges
             WHERE project_id=:project AND run_id=:run AND semantic_batch_id=:batch AND attempt_id=:attempt
            """).bind("project", Objects.requireNonNull(projectId)).bind("run", Objects.requireNonNull(runId))
            .bind("batch", Objects.requireNonNull(semanticBatchId)).bind("attempt", Objects.requireNonNull(attemptId))
            .map((row, metadata) -> new Settings(row.get("project_id", UUID.class), row.get("run_id", UUID.class),
                row.get("semantic_batch_id", UUID.class), row.get("attempt_id", UUID.class),
                row.get("semantic_task_type", String.class), row.get("model_name", String.class),
                decode(row.get("inference_manifest", String.class), row.get("inference_manifest_digest", String.class)),
                decodeTransport(row.get("transport_snapshot", String.class), row.get("transport_snapshot_digest", String.class)),
                decodeRuntimeReceipt(row.get("runtime_contract_receipt",String.class))))
            .one();
    }

    @Override
    public Mono<Settings> findCacheSourceSettings(UUID projectId, UUID runId, UUID semanticBatchId, UUID attemptId) {
        return database.sql("""
            SELECT physical.project_id, physical.run_id, physical.semantic_batch_id, physical.attempt_id,
                physical.semantic_task_type, physical.model_name,
                physical.inference_manifest::text AS inference_manifest, physical.inference_manifest_digest,
                physical.transport_snapshot::text AS transport_snapshot, physical.transport_snapshot_digest,
                physical.runtime_contract_receipt::text AS runtime_contract_receipt
              FROM public.push_semantic_cache_call_lineage reuse
              JOIN public.push_semantic_llm_exchanges physical ON physical.project_id=reuse.project_id
                AND physical.run_id=reuse.source_run_id AND physical.semantic_batch_id=reuse.source_batch_id
                AND physical.attempt_id=reuse.source_attempt_id
             WHERE reuse.project_id=:project AND reuse.run_id=:run AND reuse.semantic_batch_id=:batch
                AND reuse.attempt_id=:attempt
            """).bind("project", Objects.requireNonNull(projectId)).bind("run", Objects.requireNonNull(runId))
            .bind("batch", Objects.requireNonNull(semanticBatchId)).bind("attempt", Objects.requireNonNull(attemptId))
            .map((row, metadata) -> new Settings(row.get("project_id", UUID.class), row.get("run_id", UUID.class),
                row.get("semantic_batch_id", UUID.class), row.get("attempt_id", UUID.class),
                row.get("semantic_task_type", String.class), row.get("model_name", String.class),
                decode(row.get("inference_manifest", String.class), row.get("inference_manifest_digest", String.class)),
                decodeTransport(row.get("transport_snapshot", String.class), row.get("transport_snapshot_digest", String.class)),
                decodeRuntimeReceipt(row.get("runtime_contract_receipt",String.class))))
            .one();
    }

    private PushSemanticRuntimeContractReceipt decodeRuntimeReceipt(String json) {
        if (json==null) return null;
        try {
            var tree=objectMapper.readTree(json);
            if (!tree.hasNonNull("digest")) throw new IllegalStateException("Stored runtime receipt digest missing");
            return objectMapper.readerFor(PushSemanticRuntimeContractReceipt.class)
                .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .readValue(json);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Invalid stored runtime receipt");
        }
    }

    private PushSemanticGuardedResponseReceipt decodeGuardedResponseReceipt(String json) {
        if (json == null) return null;
        try {
            var tree = objectMapper.readTree(json);
            if (!tree.isObject() || tree.size() != 9
                || !tree.path("providerReasoningDiscarded").isBoolean()
                || !tree.path("inputTokens").isIntegralNumber() || !tree.path("inputTokens").canConvertToInt()
                || !tree.path("outputTokens").isIntegralNumber() || !tree.path("outputTokens").canConvertToInt()
                || !tree.path("totalDurationNanos").isIntegralNumber() || !tree.path("totalDurationNanos").canConvertToLong()) {
                throw new IllegalStateException("Invalid stored guarded response receipt shape");
            }
            for (var field : java.util.List.of("receiptVersion", "taskType", "securedRequestDigest", "providerOutputDigest", "digest")) {
                if (!tree.path(field).isTextual()) throw new IllegalStateException("Invalid stored guarded response receipt shape");
            }
            return objectMapper.readerFor(PushSemanticGuardedResponseReceipt.class)
                .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .without(com.fasterxml.jackson.databind.DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .readValue(json);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Invalid stored guarded response receipt");
        }
    }

    private String encode(Object manifest) {
        try {
            return objectMapper.writeValueAsString(manifest);
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Cannot encode semantic execution snapshot", error);
        }
    }

    private PushSemanticTransportSnapshot decodeTransport(String json, String digest) {
        if (json == null && digest == null) return null;
        if (json == null || digest == null || json.length() > 2048) {
            throw new IllegalStateException("Invalid stored transport snapshot");
        }
        try {
            PushSemanticTransportSnapshot snapshot = objectMapper.readerFor(PushSemanticTransportSnapshot.class)
                .with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).readValue(json);
            if (!snapshot.snapshotDigest().equals(digest)) {
                throw new IllegalStateException("Transport snapshot digest mismatch");
            }
            return snapshot;
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Cannot decode transport snapshot");
        }
    }

    private Manifest decode(String json, String digest) {
        if (json == null && digest == null) {
            return null;
        }
        try {
            Manifest manifest = objectMapper.readValue(json, Manifest.class);
            if (!manifest.manifestDigest().equals(digest)) {
                throw new IllegalStateException("Inference snapshot digest mismatch");
            }
            return manifest;
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("Cannot decode inference snapshot");
        }
    }
}
