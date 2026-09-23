package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.DatasetContext;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.FailureRow;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.ImportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.NewImportJob;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetImportStagingPort.StagedRow;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.SchemaReference;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL-only persistence for CSV staging and safe validation facts.
 * No method writes an item, dataset descriptor or revision.
 */
@Repository
public class PostgresPushDatasetImportStagingRepository
    implements PushDatasetImportStagingPort {

    private static final String ROW_VALIDATION_FAILED =
        "PUSH_DATASET_IMPORT_ROW_VALIDATION_FAILED";
    private static final String DUPLICATE_ITEM_KEY =
        "PUSH_DATASET_IMPORT_ITEM_KEY_DUPLICATE";

    private final DatabaseClient database;
    private final ObjectMapper mapper;

    public PostgresPushDatasetImportStagingRepository(
        DatabaseClient database,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
    }

    @Override
    public Mono<DatasetContext> findDatasetContext(
        UUID projectId,
        UUID datasetId
    ) {
        requireCoordinates(projectId, datasetId);
        return database.sql("""
                SELECT d.project_id, d.id AS dataset_id, d.current_revision,
                       d.status AS lifecycle, d.target_evaluator_code,
                       v.purpose, v.subject_type, v.adapter_version,
                       v.input_schema_id, v.input_schema_version,
                       v.input_schema_fingerprint,
                       v.expected_output_schema_id,
                       v.expected_output_schema_version,
                       v.expected_output_schema_fingerprint,
                       v.oracle_schema_id, v.oracle_schema_version,
                       v.oracle_schema_fingerprint,
                       v.metric_set_id, v.metric_set_version,
                       v.metric_set_fingerprint
                  FROM push_quality_datasets d
                  JOIN push_quality_dataset_versions v
                    ON v.project_id = d.project_id
                   AND v.dataset_id = d.id
                   AND v.valid_from_revision <= d.current_revision
                   AND (
                       v.valid_to_revision IS NULL
                       OR v.valid_to_revision > d.current_revision
                   )
                 WHERE d.project_id = :projectId
                   AND d.id = :datasetId
                   AND d.current_revision IS NOT NULL
                 ORDER BY v.valid_from_revision DESC, v.id
                 LIMIT 1
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, ignored) -> context(row))
            .one();
    }

    @Override
    public Mono<CreateOrReplay> createOrReplay(NewImportJob job) {
        Objects.requireNonNull(job, "job");
        return database.sql("""
                INSERT INTO push_quality_dataset_import_jobs (
                    id, project_id, dataset_id, base_revision, source_format,
                    source_sha256, source_size_bytes, parser_contract_version,
                    request_fingerprint, idempotency_key_hash, status,
                    retention_expires_at, created_by, created_at, updated_at
                ) VALUES (
                    :id, :projectId, :datasetId, :baseRevision, 'CSV',
                    :sourceSha256, :sourceSizeBytes, :parserContractVersion,
                    :requestFingerprint, :idempotencyKeyHash, 'STAGING',
                    :retentionExpiresAt, :createdBy, :createdAt, :createdAt
                )
                ON CONFLICT (project_id, created_by, idempotency_key_hash)
                DO NOTHING
                RETURNING id
                """)
            .bind("id", job.importJobId())
            .bind("projectId", job.projectId())
            .bind("datasetId", job.datasetId())
            .bind("baseRevision", job.baseRevision())
            .bind("sourceSha256", job.sourceSha256())
            .bind("sourceSizeBytes", job.sourceSizeBytes())
            .bind("parserContractVersion", job.parserContractVersion())
            .bind("requestFingerprint", job.requestFingerprint())
            .bind("idempotencyKeyHash", job.idempotencyKeyHash())
            .bind("retentionExpiresAt", job.retentionExpiresAt())
            .bind("createdBy", job.actor())
            .bind("createdAt", job.createdAt())
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one()
            .flatMap(createdId -> findJob(
                job.projectId(),
                job.datasetId(),
                createdId
            ).map(stored -> new CreateOrReplay(stored, true, true)))
            .switchIfEmpty(findIdempotencyReplay(job));
    }

    @Override
    public Mono<Void> stage(StagedRow row) {
        Objects.requireNonNull(row, "row");
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_quality_dataset_import_rows (
                    id, import_job_id, project_id, dataset_id, source_row_number,
                    raw_record, raw_record_sha256, item_key, input_payload,
                    oracle_payload, input_sha256, oracle_sha256,
                    validation_status, failure_code, failure_path, created_at
                ) VALUES (
                    :id, :importJobId, :projectId, :datasetId, :sourceRowNumber,
                    :rawRecord, :rawRecordSha256, :itemKey, :inputPayload,
                    :oraclePayload, :inputSha256, :oracleSha256,
                    :validationStatus, :failureCode, :failurePath, :createdAt
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("importJobId", row.importJobId())
            .bind("projectId", row.projectId())
            .bind("datasetId", row.datasetId())
            .bind("sourceRowNumber", row.sourceRowNumber())
            .bind("rawRecord", json(row.rawRecord()))
            .bind("rawRecordSha256", row.rawRecordSha256())
            .bind("validationStatus", row.validationStatus().name())
            .bind("createdAt", row.createdAt());
        statement = bindNullable(
            statement,
            "itemKey",
            row.itemKey(),
            String.class
        );
        statement = bindNullableJson(
            statement,
            "inputPayload",
            row.inputPayload()
        );
        statement = bindNullableJson(
            statement,
            "oraclePayload",
            row.oraclePayload()
        );
        statement = bindNullable(
            statement,
            "inputSha256",
            row.inputSha256(),
            String.class
        );
        statement = bindNullable(
            statement,
            "oracleSha256",
            row.oracleSha256(),
            String.class
        );
        statement = bindNullable(
            statement,
            "failureCode",
            row.failureCode(),
            String.class
        );
        statement = bindNullable(
            statement,
            "failurePath",
            row.failurePath(),
            String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    @Override
    public Mono<Void> invalidateDuplicateItemKeys(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        return database.sql("""
                UPDATE push_quality_dataset_import_rows row
                   SET validation_status = 'INVALID',
                       failure_code = :failureCode,
                       failure_path = 'itemKey',
                       input_payload = NULL,
                       oracle_payload = NULL,
                       input_sha256 = NULL,
                       oracle_sha256 = NULL
                 WHERE row.project_id = :projectId
                   AND row.dataset_id = :datasetId
                   AND row.import_job_id = :importJobId
                   AND row.validation_status = 'VALID'
                   AND row.item_key IS NOT NULL
                   AND lower(row.item_key) IN (
                       SELECT lower(candidate.item_key)
                         FROM push_quality_dataset_import_rows candidate
                        WHERE candidate.project_id = :projectId
                          AND candidate.dataset_id = :datasetId
                          AND candidate.import_job_id = :importJobId
                          AND candidate.validation_status = 'VALID'
                          AND candidate.item_key IS NOT NULL
                     GROUP BY lower(candidate.item_key)
                       HAVING count(*) > 1
                   )
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .bind("failureCode", DUPLICATE_ITEM_KEY)
            .fetch().rowsUpdated()
            .then();
    }

    @Override
    public Mono<ImportJob> finishValidation(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        Instant completedAt
    ) {
        return terminal(
            projectId,
            datasetId,
            importJobId,
            null,
            Objects.requireNonNull(completedAt, "completedAt")
        );
    }

    @Override
    public Mono<ImportJob> fail(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        String failureCode,
        Instant completedAt
    ) {
        return terminal(
            projectId,
            datasetId,
            importJobId,
            Objects.requireNonNull(failureCode, "failureCode"),
            Objects.requireNonNull(completedAt, "completedAt")
        );
    }

    @Override
    public Mono<ImportJob> lockForCommit(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        return database.sql("""
                SELECT j.id AS import_job_id, j.project_id, j.dataset_id,
                       j.base_revision, j.committed_revision, j.status,
                       j.source_size_bytes, j.source_sha256,
                       j.staged_row_count, j.valid_row_count,
                       j.invalid_row_count, j.failure_code, j.created_at,
                       j.completed_at,
                       r.content_sha256 AS failure_report_sha256
                  FROM push_quality_dataset_import_jobs j
             LEFT JOIN push_quality_dataset_import_failure_reports r
                    ON r.import_job_id = j.id
                   AND r.project_id = j.project_id
                   AND r.dataset_id = j.dataset_id
                 WHERE j.project_id = :projectId
                   AND j.dataset_id = :datasetId
                   AND j.id = :importJobId
                 FOR UPDATE OF j
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .map((row, ignored) -> job(row))
            .one();
    }

    @Override
    public Flux<CommittableRow> listValidRows(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        return database.sql("""
                SELECT source_row_number, item_key,
                       input_payload::text AS input_payload_json,
                       oracle_payload::text AS oracle_payload_json,
                       input_sha256, oracle_sha256
                  FROM push_quality_dataset_import_rows
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND import_job_id = :importJobId
                   AND validation_status = 'VALID'
              ORDER BY source_row_number
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .map((row, ignored) -> new CommittableRow(
                projectId,
                datasetId,
                importJobId,
                required(row, "source_row_number", Integer.class),
                required(row, "item_key", String.class),
                objectJson(row, "input_payload_json"),
                objectJson(row, "oracle_payload_json"),
                required(row, "input_sha256", String.class),
                required(row, "oracle_sha256", String.class)
            ))
            .all();
    }

    @Override
    public Mono<Boolean> hasCurrentItemKeyConflict(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1
                      FROM push_quality_dataset_import_rows staged
                      JOIN push_quality_dataset_items item
                        ON item.project_id = staged.project_id
                       AND item.dataset_id = staged.dataset_id
                       AND lower(item.item_key) = lower(staged.item_key)
                     WHERE staged.project_id = :projectId
                       AND staged.dataset_id = :datasetId
                       AND staged.import_job_id = :importJobId
                       AND staged.validation_status = 'VALID'
                ) AS conflicting
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .map((row, ignored) -> required(row, "conflicting", Boolean.class))
            .one();
    }

    @Override
    public Mono<ImportJob> completeCommit(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        long committedRevision,
        long expectedValidRowCount,
        Instant completedAt
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        Objects.requireNonNull(completedAt, "completedAt");
        if (committedRevision < 1 || expectedValidRowCount < 1
            || expectedValidRowCount > 100_000) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_IMPORT_COMMIT_COMPLETION_INVALID"
            );
        }
        return database.sql("""
                UPDATE push_quality_dataset_import_rows
                   SET validation_status = 'COMMITTED'
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND import_job_id = :importJobId
                   AND validation_status = 'VALID'
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .fetch().rowsUpdated()
            .flatMap(updatedRows -> updatedRows == expectedValidRowCount
                ? database.sql("""
                    UPDATE push_quality_dataset_import_jobs
                       SET status = 'COMPLETED',
                           committed_revision = :committedRevision,
                           failure_code = NULL,
                           completed_at = :completedAt,
                           updated_at = :completedAt
                     WHERE project_id = :projectId
                       AND dataset_id = :datasetId
                       AND id = :importJobId
                       AND status = 'READY_TO_COMMIT'
                       AND valid_row_count = :expectedValidRowCount
                       AND invalid_row_count = 0
                    """)
                    .bind("projectId", projectId)
                    .bind("datasetId", datasetId)
                    .bind("importJobId", importJobId)
                    .bind("committedRevision", committedRevision)
                    .bind("expectedValidRowCount", expectedValidRowCount)
                    .bind("completedAt", completedAt)
                    .fetch().rowsUpdated()
                    .flatMap(updatedJob -> updatedJob == 1
                        ? findJob(projectId, datasetId, importJobId)
                        : Mono.error(new IllegalStateException(
                            "PUSH_DATASET_IMPORT_COMMIT_STATE_CONFLICT"
                        )))
                : Mono.error(new IllegalStateException(
                    "PUSH_DATASET_IMPORT_COMMIT_ROW_COUNT_CONFLICT"
                )));
    }

    @Override
    public Mono<ImportJob> findJob(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        return database.sql("""
                SELECT j.id AS import_job_id, j.project_id, j.dataset_id,
                       j.base_revision, j.committed_revision, j.status,
                       j.source_size_bytes,
                       j.source_sha256, j.staged_row_count, j.valid_row_count,
                       j.invalid_row_count, j.failure_code, j.created_at,
                       j.completed_at, r.content_sha256 AS failure_report_sha256
                  FROM push_quality_dataset_import_jobs j
             LEFT JOIN push_quality_dataset_import_failure_reports r
                    ON r.import_job_id = j.id
                   AND r.project_id = j.project_id
                   AND r.dataset_id = j.dataset_id
                 WHERE j.project_id = :projectId
                   AND j.dataset_id = :datasetId
                   AND j.id = :importJobId
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .map((row, ignored) -> job(row))
            .one();
    }

    @Override
    public Flux<FailureRow> listFailures(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int afterRowNumber,
        int limit
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        if (afterRowNumber < 0 || afterRowNumber > 100_000
            || limit < 1 || limit > 100) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_IMPORT_FAILURE_PAGE_INVALID"
            );
        }
        return database.sql("""
                SELECT source_row_number, failure_code, failure_path
                  FROM push_quality_dataset_import_rows
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND import_job_id = :importJobId
                   AND validation_status = 'INVALID'
                   AND source_row_number > :afterRowNumber
              ORDER BY source_row_number
                 LIMIT :limit
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .bind("afterRowNumber", afterRowNumber)
            .bind("limit", limit)
            .map((row, ignored) -> new FailureRow(
                required(row, "source_row_number", Integer.class),
                required(row, "failure_code", String.class),
                required(row, "failure_path", String.class)
            ))
            .all();
    }

    private Mono<ImportJob> terminal(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        String forcedFailureCode,
        Instant completedAt
    ) {
        requireCoordinates(projectId, datasetId);
        Objects.requireNonNull(importJobId, "importJobId");
        String sql = forcedFailureCode == null
            ? """
                WITH counts AS (
                    SELECT count(*)::integer AS staged_row_count,
                           count(*) FILTER (
                               WHERE validation_status = 'VALID'
                           )::integer AS valid_row_count,
                           count(*) FILTER (
                               WHERE validation_status = 'INVALID'
                           )::integer AS invalid_row_count
                      FROM push_quality_dataset_import_rows
                     WHERE project_id = :projectId
                       AND dataset_id = :datasetId
                       AND import_job_id = :importJobId
                )
                UPDATE push_quality_dataset_import_jobs job
                   SET staged_row_count = counts.staged_row_count,
                       valid_row_count = counts.valid_row_count,
                       invalid_row_count = counts.invalid_row_count,
                       status = CASE
                           WHEN counts.invalid_row_count = 0
                               THEN 'READY_TO_COMMIT'
                           ELSE 'FAILED'
                       END,
                       failure_code = CASE
                           WHEN counts.invalid_row_count = 0 THEN NULL
                           ELSE :rowValidationFailed
                       END,
                       committed_revision = NULL,
                       completed_at = :completedAt,
                       updated_at = :completedAt
                  FROM counts
                 WHERE job.project_id = :projectId
                   AND job.dataset_id = :datasetId
                   AND job.id = :importJobId
                """
            : """
                WITH counts AS (
                    SELECT count(*)::integer AS staged_row_count,
                           count(*) FILTER (
                               WHERE validation_status = 'VALID'
                           )::integer AS valid_row_count,
                           count(*) FILTER (
                               WHERE validation_status = 'INVALID'
                           )::integer AS invalid_row_count
                      FROM push_quality_dataset_import_rows
                     WHERE project_id = :projectId
                       AND dataset_id = :datasetId
                       AND import_job_id = :importJobId
                )
                UPDATE push_quality_dataset_import_jobs job
                   SET staged_row_count = counts.staged_row_count,
                       valid_row_count = counts.valid_row_count,
                       invalid_row_count = counts.invalid_row_count,
                       status = 'FAILED',
                       failure_code = :failureCode,
                       committed_revision = NULL,
                       completed_at = :completedAt,
                       updated_at = :completedAt
                  FROM counts
                 WHERE job.project_id = :projectId
                   AND job.dataset_id = :datasetId
                   AND job.id = :importJobId
                """;
        DatabaseClient.GenericExecuteSpec statement = database.sql(sql)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("importJobId", importJobId)
            .bind("completedAt", completedAt);
        statement = forcedFailureCode == null
            ? statement.bind("rowValidationFailed", ROW_VALIDATION_FAILED)
            : statement.bind("failureCode", forcedFailureCode);
        return statement.fetch().rowsUpdated()
            .flatMap(updated -> updated == 1
                ? findJob(projectId, datasetId, importJobId)
                : Mono.empty());
    }

    private DatasetContext context(Row row) {
        return new DatasetContext(
            required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class),
            required(row, "current_revision", Long.class),
            DatasetPurpose.valueOf(required(row, "purpose", String.class)),
            DatasetStatus.valueOf(required(row, "lifecycle", String.class)),
            required(row, "subject_type", String.class),
            required(row, "adapter_version", Integer.class),
            schemaReference(row, "input_schema"),
            schemaReference(row, "expected_output_schema"),
            schemaReference(row, "oracle_schema"),
            schemaReference(row, "metric_set"),
            row.get("target_evaluator_code", String.class)
        );
    }

    private ImportJob job(Row row) {
        OffsetDateTime completedAt = row.get(
            "completed_at",
            OffsetDateTime.class
        );
        return new ImportJob(
            required(row, "import_job_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class),
            required(row, "base_revision", Long.class),
            row.get("committed_revision", Long.class),
            required(row, "status", String.class),
            required(row, "source_size_bytes", Long.class),
            required(row, "source_sha256", String.class),
            required(row, "staged_row_count", Integer.class),
            required(row, "valid_row_count", Integer.class),
            required(row, "invalid_row_count", Integer.class),
            row.get("failure_code", String.class),
            row.get("failure_report_sha256", String.class),
            required(row, "created_at", OffsetDateTime.class).toInstant(),
            completedAt == null ? null : completedAt.toInstant()
        );
    }

    private SchemaReference schemaReference(Row row, String prefix) {
        return new SchemaReference(
            required(row, prefix + "_id", String.class),
            required(row, prefix + "_version", Integer.class),
            required(row, prefix + "_fingerprint", String.class)
        );
    }

    private Json json(JsonNode value) {
        try {
            return Json.of(mapper.writeValueAsString(value));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_IMPORT_JSON_SERIALIZATION_FAILED",
                error
            );
        }
    }

    private Mono<CreateOrReplay> findIdempotencyReplay(NewImportJob job) {
        return database.sql("""
                SELECT id AS import_job_id, dataset_id, request_fingerprint
                  FROM push_quality_dataset_import_jobs
                 WHERE project_id = :projectId
                   AND created_by = :createdBy
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", job.projectId())
            .bind("createdBy", job.actor())
            .bind("idempotencyKeyHash", job.idempotencyKeyHash())
            .map((row, ignored) -> new IdempotencyReplay(
                required(row, "import_job_id", UUID.class),
                required(row, "dataset_id", UUID.class),
                required(row, "request_fingerprint", String.class)
            ))
            .one()
            .flatMap(existing -> findJob(
                job.projectId(),
                existing.datasetId(),
                existing.importJobId()
            ).map(stored -> new CreateOrReplay(
                stored,
                false,
                existing.requestFingerprint().equals(job.requestFingerprint())
            )));
    }

    private ObjectNode objectJson(Row row, String column) {
        String payload = required(row, column, String.class);
        try {
            JsonNode parsed = mapper.readTree(payload);
            if (parsed == null || !parsed.isObject()) {
                throw new IllegalStateException(
                    "PUSH_DATASET_IMPORT_COMMIT_PAYLOAD_INVALID"
                );
            }
            return (ObjectNode) parsed;
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_IMPORT_COMMIT_PAYLOAD_INVALID",
                error
            );
        }
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec statement,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null
            ? statement.bindNull(name, type)
            : statement.bind(name, value);
    }

    private DatabaseClient.GenericExecuteSpec bindNullableJson(
        DatabaseClient.GenericExecuteSpec statement,
        String name,
        JsonNode value
    ) {
        return value == null
            ? statement.bindNull(name, Json.class)
            : statement.bind(name, json(value));
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_IMPORT_ROW_INVALID:" + column
            );
        }
        return value;
    }

    private static void requireCoordinates(UUID projectId, UUID datasetId) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(datasetId, "datasetId");
    }

    private record IdempotencyReplay(
        UUID importJobId,
        UUID datasetId,
        String requestFingerprint
    ) {
    }
}
