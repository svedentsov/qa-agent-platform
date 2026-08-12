package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.EvaluationSubjectType;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchAccess.ExpectedReference;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchMetadataPort;
import com.svedentsov.qa.pushquality.application.PushSemanticBatchVersions;
import com.svedentsov.qa.pushquality.application.PushSemanticPrivateArtifactPort.StoredSemanticArtifact;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable private semantic metadata and backend-only finding persistence.
 */
@Repository
public class PostgresPushSemanticRepository
    implements PushSemanticBatchMetadataPort {

    private static final TypeReference<List<ExpectedReference>>
        EXPECTED_REFERENCES = new TypeReference<>() {
    };

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresPushSemanticRepository(
        DatabaseClient database,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<BatchMetadataWriteResult> putBatchIfAbsent(
        PersistedSemanticBatch batch
    ) {
        Objects.requireNonNull(batch, "batch");
        return database.sql("""
                INSERT INTO push_semantic_batches (
                    id, project_id, run_id,
                    evaluation_subject_type, evaluation_subject_id,
                    artifact_id, semantic_task_type,
                    config_fingerprint, task_input_fingerprint,
                    batch_fingerprint, versions_json,
                    expected_references_json, artifact_locator,
                    artifact_plaintext_sha256,
                    artifact_plaintext_bytes, status,
                    retention_deadline, created_at, updated_at
                ) VALUES (
                    :id, :projectId, :runId,
                    :subjectType, :subjectId,
                    :artifactId, :taskType,
                    :configFingerprint, :taskInputFingerprint,
                    :batchFingerprint, :versions,
                    :expectedReferences, :artifactLocator,
                    :artifactDigest, :artifactBytes, :status,
                    :retentionDeadline, :createdAt, :createdAt
                )
                ON CONFLICT (id) DO NOTHING
                """)
            .bind("id", batch.semanticBatchId())
            .bind("projectId", batch.projectId())
            .bind("runId", batch.runId())
            .bind(
                "subjectType",
                batch.evaluationSubjectType().name()
            )
            .bind("subjectId", batch.evaluationSubjectId())
            .bind("artifactId", batch.artifactId())
            .bind("taskType", batch.taskType().name())
            .bind(
                "configFingerprint",
                batch.configFingerprint()
            )
            .bind(
                "taskInputFingerprint",
                batch.taskInputFingerprint()
            )
            .bind("batchFingerprint", batch.batchFingerprint())
            .bind("versions", json(batch.versions()))
            .bind(
                "expectedReferences",
                json(batch.expectedReferences())
            )
            .bind("artifactLocator", batch.artifact().locator())
            .bind(
                "artifactDigest",
                batch.artifact().plaintextSha256()
            )
            .bind(
                "artifactBytes",
                batch.artifact().plaintextBytes()
            )
            .bind("status", batch.status().name())
            .bind(
                "retentionDeadline",
                timestamp(batch.retentionDeadline())
            )
            .bind("createdAt", timestamp(batch.createdAt()))
            .fetch()
            .rowsUpdated()
            .flatMap(inserted -> findBatch(
                batch.projectId(),
                batch.semanticBatchId()
            ).switchIfEmpty(Mono.error(new IllegalStateException(
                "semantic batch persistence failed"
            ))).flatMap(stored -> stored.equals(batch)
                ? Mono.just(new BatchMetadataWriteResult(
                batch.semanticBatchId(),
                batch.batchFingerprint(),
                inserted == 0
            ))
                : Mono.error(new IllegalStateException(
                "semantic batch idempotency mismatch"
            ))));
    }

    @Override
    public Mono<PersistedSemanticBatch> findBatch(
        UUID projectId,
        UUID semanticBatchId
    ) {
        return database.sql("""
                SELECT batch.project_id, batch.run_id,
                       batch.evaluation_subject_type,
                       batch.evaluation_subject_id,
                       batch.id, batch.artifact_id,
                       batch.semantic_task_type,
                       batch.config_fingerprint,
                       batch.task_input_fingerprint,
                       batch.batch_fingerprint,
                       batch.versions_json,
                       batch.expected_references_json,
                       batch.artifact_locator,
                       batch.artifact_plaintext_sha256,
                       batch.artifact_plaintext_bytes,
                       CASE
                           WHEN run.deleted_at IS NOT NULL
                               OR run.source_state = 'DELETED'
                               OR batch.retention_deadline
                                   <= clock_timestamp()
                               THEN 'EXPIRED'
                           ELSE batch.status
                       END AS status,
                       batch.retention_deadline,
                       batch.created_at
                  FROM push_semantic_batches batch
                  JOIN push_evaluation_runs run
                    ON run.id = batch.run_id
                   AND run.project_id = batch.project_id
                 WHERE batch.project_id = :projectId
                   AND batch.id = :semanticBatchId
                """)
            .bind("projectId", projectId)
            .bind("semanticBatchId", semanticBatchId)
            .map((row, ignored) -> new PersistedSemanticBatch(
                required(row.get("project_id"), UUID.class),
                required(row.get("run_id"), UUID.class),
                EvaluationSubjectType.valueOf(
                    text(row.get("evaluation_subject_type"))
                ),
                required(
                    row.get("evaluation_subject_id"),
                    UUID.class
                ),
                required(row.get("id"), UUID.class),
                required(row.get("artifact_id"), UUID.class),
                SemanticTaskType.valueOf(
                    text(row.get("semantic_task_type"))
                ),
                text(row.get("config_fingerprint")),
                text(row.get("task_input_fingerprint")),
                text(row.get("batch_fingerprint")),
                read(
                    row.get("versions_json"),
                    PushSemanticBatchVersions.class
                ),
                read(
                    row.get("expected_references_json"),
                    EXPECTED_REFERENCES
                ),
                new StoredSemanticArtifact(
                    text(row.get("artifact_locator")),
                    text(row.get(
                        "artifact_plaintext_sha256"
                    )),
                    number(row.get(
                        "artifact_plaintext_bytes"
                    ))
                ),
                SemanticBatchStatus.valueOf(
                    text(row.get("status"))
                ),
                instant(row.get("retention_deadline")),
                instant(row.get("created_at"))
            ))
            .one();
    }

    @Override
    public Mono<StageMetadataWriteResult> putStageResultIfAbsent(
        PersistedSemanticStageResult result
    ) {
        Objects.requireNonNull(result, "result");
        return database.sql("""
                INSERT INTO push_semantic_stage_results (
                    id, project_id, run_id, semantic_batch_id,
                    semantic_execution_id, stage_attempt_id,
                    semantic_task_type, config_fingerprint,
                    output_schema_version, output_fingerprint,
                    result_count, artifact_id, artifact_locator,
                    artifact_plaintext_sha256,
                    artifact_plaintext_bytes, created_at
                )
                SELECT
                    :id, :projectId, :runId, :semanticBatchId,
                    :semanticExecutionId, :stageAttemptId,
                    :taskType, :configFingerprint,
                    :outputSchemaVersion, :outputFingerprint,
                    :resultCount, :artifactId, :artifactLocator,
                    :artifactDigest, :artifactBytes, :createdAt
                  FROM push_semantic_batches batch
                  JOIN push_evaluation_runs run
                    ON run.id = batch.run_id
                   AND run.project_id = batch.project_id
                   AND run.deleted_at IS NULL
                   AND run.source_state <> 'DELETED'
                  JOIN push_semantic_stage_attempts attempt
                    ON attempt.id = :stageAttemptId
                   AND attempt.semantic_batch_id =
                       :semanticBatchId
                   AND attempt.semantic_execution_id =
                       :semanticExecutionId
                   AND attempt.semantic_task_type = :taskType
                   AND attempt.status = 'RUNNING'
                 WHERE batch.id = :semanticBatchId
                   AND batch.project_id = :projectId
                   AND batch.run_id = :runId
                   AND batch.semantic_task_type = :taskType
                   AND batch.config_fingerprint =
                       :configFingerprint
                   AND batch.status = 'READY'
                   AND batch.versions_json
                       ->> 'outputSchemaVersion' =
                       :outputSchemaVersion
                   AND batch.created_at <= :createdAt
                   AND batch.retention_deadline > :createdAt
                ON CONFLICT (id) DO NOTHING
                """)
            .bind("id", result.stageResultId())
            .bind("projectId", result.projectId())
            .bind("runId", result.runId())
            .bind("semanticBatchId", result.semanticBatchId())
            .bind(
                "semanticExecutionId",
                result.semanticExecutionId()
            )
            .bind("stageAttemptId", result.stageAttemptId())
            .bind("taskType", result.taskType().name())
            .bind(
                "configFingerprint",
                result.configFingerprint()
            )
            .bind(
                "outputSchemaVersion",
                result.outputSchemaVersion()
            )
            .bind(
                "outputFingerprint",
                result.outputFingerprint()
            )
            .bind("resultCount", result.resultCount())
            .bind("artifactId", result.artifactId())
            .bind("artifactLocator", result.artifact().locator())
            .bind(
                "artifactDigest",
                result.artifact().plaintextSha256()
            )
            .bind(
                "artifactBytes",
                result.artifact().plaintextBytes()
            )
            .bind("createdAt", timestamp(result.createdAt()))
            .fetch()
            .rowsUpdated()
            .flatMap(inserted -> findStageResult(
                result.projectId(),
                result.stageResultId()
            ).switchIfEmpty(Mono.error(new IllegalStateException(
                "semantic stage-result persistence failed"
            ))).flatMap(stored -> stored.equals(result)
                ? Mono.just(new StageMetadataWriteResult(
                result.stageResultId(),
                result.outputFingerprint(),
                inserted == 0
            ))
                : Mono.error(new IllegalStateException(
                "semantic stage-result idempotency mismatch"
            ))));
    }

    @Override
    public Mono<PersistedSemanticStageResult> findStageResult(
        UUID projectId,
        UUID stageResultId
    ) {
        return database.sql("""
                SELECT project_id, run_id, semantic_batch_id, id,
                       semantic_execution_id, stage_attempt_id,
                       semantic_task_type, config_fingerprint,
                       output_schema_version, output_fingerprint,
                       result_count, artifact_id, artifact_locator,
                       artifact_plaintext_sha256,
                       artifact_plaintext_bytes, created_at
                  FROM push_semantic_stage_results
                 WHERE project_id = :projectId
                   AND id = :stageResultId
                """)
            .bind("projectId", projectId)
            .bind("stageResultId", stageResultId)
            .map((row, ignored) -> new PersistedSemanticStageResult(
                required(row.get("project_id"), UUID.class),
                required(row.get("run_id"), UUID.class),
                required(
                    row.get("semantic_batch_id"),
                    UUID.class
                ),
                required(row.get("id"), UUID.class),
                required(
                    row.get("semantic_execution_id"),
                    UUID.class
                ),
                required(
                    row.get("stage_attempt_id"),
                    UUID.class
                ),
                SemanticTaskType.valueOf(
                    text(row.get("semantic_task_type"))
                ),
                text(row.get("config_fingerprint")),
                text(row.get("output_schema_version")),
                text(row.get("output_fingerprint")),
                number(row.get("result_count")),
                required(row.get("artifact_id"), UUID.class),
                new StoredSemanticArtifact(
                    text(row.get("artifact_locator")),
                    text(row.get(
                        "artifact_plaintext_sha256"
                    )),
                    number(row.get(
                        "artifact_plaintext_bytes"
                    ))
                ),
                instant(row.get("created_at"))
            ))
            .one();
    }

    @Override
    public Mono<PersistedSemanticStageResult> findStageResultByAttempt(
        UUID projectId,
        UUID semanticBatchId,
        UUID semanticExecutionId,
        UUID stageAttemptId
    ) {
        return database.sql("""
                SELECT project_id, run_id, semantic_batch_id, id,
                       semantic_execution_id, stage_attempt_id,
                       semantic_task_type, config_fingerprint,
                       output_schema_version, output_fingerprint,
                       result_count, artifact_id, artifact_locator,
                       artifact_plaintext_sha256,
                       artifact_plaintext_bytes, created_at
                  FROM push_semantic_stage_results
                 WHERE project_id = :projectId
                   AND semantic_batch_id = :semanticBatchId
                   AND semantic_execution_id = :semanticExecutionId
                   AND stage_attempt_id = :stageAttemptId
                """)
            .bind("projectId", projectId)
            .bind("semanticBatchId", semanticBatchId)
            .bind("semanticExecutionId", semanticExecutionId)
            .bind("stageAttemptId", stageAttemptId)
            .map((row, ignored) -> new PersistedSemanticStageResult(
                required(row.get("project_id"), UUID.class),
                required(row.get("run_id"), UUID.class),
                required(
                    row.get("semantic_batch_id"),
                    UUID.class
                ),
                required(row.get("id"), UUID.class),
                required(
                    row.get("semantic_execution_id"),
                    UUID.class
                ),
                required(
                    row.get("stage_attempt_id"),
                    UUID.class
                ),
                SemanticTaskType.valueOf(
                    text(row.get("semantic_task_type"))
                ),
                text(row.get("config_fingerprint")),
                text(row.get("output_schema_version")),
                text(row.get("output_fingerprint")),
                number(row.get("result_count")),
                required(row.get("artifact_id"), UUID.class),
                new StoredSemanticArtifact(
                    text(row.get("artifact_locator")),
                    text(row.get(
                        "artifact_plaintext_sha256"
                    )),
                    number(row.get(
                        "artifact_plaintext_bytes"
                    ))
                ),
                instant(row.get("created_at"))
            ))
            .one();
    }

    private Json json(Object value) {
        try {
            return Json.of(mapper.writeValueAsString(value));
        } catch (Exception exception) {
            throw new IllegalStateException(
                "could not serialize push semantic metadata",
                exception
            );
        }
    }

    private <T> T read(Object value, Class<T> type) {
        try {
            return mapper.readValue(jsonText(value), type);
        } catch (Exception exception) {
            throw new IllegalStateException(
                "stored push semantic metadata is invalid",
                exception
            );
        }
    }

    private <T> T read(Object value, TypeReference<T> type) {
        try {
            return mapper.readValue(jsonText(value), type);
        } catch (Exception exception) {
            throw new IllegalStateException(
                "stored push semantic metadata is invalid",
                exception
            );
        }
    }

    private static String jsonText(Object value) {
        if (value instanceof Json json) {
            return json.asString();
        }
        return String.valueOf(value);
    }

    private static <T> T required(Object value, Class<T> type) {
        if (!type.isInstance(value)) {
            throw new IllegalStateException(
                "required push semantic value is missing"
            );
        }
        return type.cast(value);
    }

    private static String text(Object value) {
        if (value == null) {
            throw new IllegalStateException(
                "required push semantic text is missing"
            );
        }
        return String.valueOf(value);
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException(
            "required push semantic number is missing"
        );
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException(
            "required push semantic count is missing"
        );
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime dateTime) {
            return dateTime.toInstant();
        }
        throw new IllegalStateException(
            "required push semantic timestamp is missing"
        );
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

}
