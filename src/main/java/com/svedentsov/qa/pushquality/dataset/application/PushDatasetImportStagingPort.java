package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.SchemaReference;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * PostgreSQL staging boundary for the versioned dataset CSV import protocol.
 *
 * <p>The boundary owns durable staged rows and their one-way commit state.
 * The application commit service owns authorization, aggregate locking and
 * the single successor revision; this port never derives a latest revision
 * or performs a fallback revalidation.</p>
 */
public interface PushDatasetImportStagingPort {

    Mono<DatasetContext> findDatasetContext(UUID projectId, UUID datasetId);

    Mono<CreateOrReplay> createOrReplay(NewImportJob job);

    Mono<Void> stage(StagedRow row);

    Mono<Void> invalidateDuplicateItemKeys(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    );

    Mono<ImportJob> finishValidation(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        Instant completedAt
    );

    Mono<ImportJob> fail(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        String failureCode,
        Instant completedAt
    );

    /**
     * Locks one import job for an atomic commit transaction.  The caller must
     * use the same reactive transaction for aggregate locking, revision
     * allocation, item insertion and terminal completion.
     */
    Mono<ImportJob> lockForCommit(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    );

    /**
     * Streams only canonical valid rows in source order.  It intentionally
     * does not materialize an import collection in heap.
     */
    Flux<CommittableRow> listValidRows(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    );

    Mono<Boolean> hasCurrentItemKeyConflict(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    );

    /**
     * Marks all valid rows and the owning job terminal in the surrounding
     * atomic commit transaction.
     */
    Mono<ImportJob> completeCommit(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        long committedRevision,
        long expectedValidRowCount,
        Instant completedAt
    );

    Mono<ImportJob> findJob(
        UUID projectId,
        UUID datasetId,
        UUID importJobId
    );

    Flux<FailureRow> listFailures(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int afterRowNumber,
        int limit
    );

    record DatasetContext(
        UUID projectId,
        UUID datasetId,
        long currentRevision,
        DatasetPurpose purpose,
        DatasetStatus lifecycle,
        String subjectType,
        int adapterVersion,
        SchemaReference inputSchema,
        SchemaReference expectedOutputSchema,
        SchemaReference oracleSchema,
        SchemaReference metricSet,
        String targetEvaluatorCode
    ) {
        public DatasetContext {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            if (currentRevision < 1 || adapterVersion < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_CONTEXT_INVALID"
                );
            }
            Objects.requireNonNull(purpose, "purpose");
            Objects.requireNonNull(lifecycle, "lifecycle");
            subjectType = requiredText(subjectType, "subjectType", 120);
            Objects.requireNonNull(inputSchema, "inputSchema");
            Objects.requireNonNull(expectedOutputSchema, "expectedOutputSchema");
            Objects.requireNonNull(oracleSchema, "oracleSchema");
            Objects.requireNonNull(metricSet, "metricSet");
            targetEvaluatorCode = nullableText(
                targetEvaluatorCode,
                "targetEvaluatorCode",
                120
            );
        }
    }

    record NewImportJob(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        long baseRevision,
        String sourceSha256,
        long sourceSizeBytes,
        String parserContractVersion,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actor,
        Instant createdAt,
        Instant retentionExpiresAt
    ) {
        public NewImportJob {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(importJobId, "importJobId");
            if (baseRevision < 1 || sourceSizeBytes < 1
                || sourceSizeBytes > 10_485_760) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_JOB_INVALID"
                );
            }
            sourceSha256 = hash(sourceSha256, "sourceSha256");
            parserContractVersion = requiredText(
                parserContractVersion, "parserContractVersion", 120
            );
            requestFingerprint = hash(requestFingerprint, "requestFingerprint");
            idempotencyKeyHash = hash(
                idempotencyKeyHash, "idempotencyKeyHash"
            );
            actor = requiredText(actor, "actor", 255);
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(retentionExpiresAt, "retentionExpiresAt");
            if (!retentionExpiresAt.isAfter(createdAt)
                || retentionExpiresAt.isAfter(createdAt.plusSeconds(86_400))) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_RETENTION_INVALID"
                );
            }
        }
    }

    record CreateOrReplay(
        ImportJob job,
        boolean newlyCreated,
        boolean requestMatches
    ) {
        public CreateOrReplay {
            Objects.requireNonNull(job, "job");
            if (newlyCreated && !requestMatches) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_IDEMPOTENCY_RESULT_INVALID"
                );
            }
        }
    }

    record StagedRow(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int sourceRowNumber,
        JsonNode rawRecord,
        String rawRecordSha256,
        String itemKey,
        JsonNode inputPayload,
        JsonNode oraclePayload,
        String inputSha256,
        String oracleSha256,
        ValidationStatus validationStatus,
        String failureCode,
        String failurePath,
        Instant createdAt
    ) {
        public StagedRow {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(importJobId, "importJobId");
            if (sourceRowNumber < 1 || sourceRowNumber > 100_000) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_ROW_NUMBER_INVALID"
                );
            }
            if (rawRecord == null || !rawRecord.isArray()) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_RAW_RECORD_INVALID"
                );
            }
            rawRecordSha256 = hash(rawRecordSha256, "rawRecordSha256");
            itemKey = nullableText(itemKey, "itemKey", 160);
            Objects.requireNonNull(validationStatus, "validationStatus");
            if (validationStatus == ValidationStatus.VALID) {
                if (inputPayload == null || !inputPayload.isObject()
                    || oraclePayload == null || !oraclePayload.isObject()
                    || inputSha256 == null || oracleSha256 == null
                    || failureCode != null || failurePath != null) {
                    throw new IllegalArgumentException(
                        "PUSH_DATASET_IMPORT_VALID_ROW_INVALID"
                    );
                }
                inputSha256 = hash(inputSha256, "inputSha256");
                oracleSha256 = hash(oracleSha256, "oracleSha256");
            } else if (validationStatus == ValidationStatus.INVALID) {
                failureCode = code(failureCode, "failureCode");
                failurePath = path(failurePath);
                inputPayload = null;
                oraclePayload = null;
                inputSha256 = null;
                oracleSha256 = null;
            } else {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_STAGING_STATUS_INVALID"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    record CommittableRow(
        UUID projectId,
        UUID datasetId,
        UUID importJobId,
        int sourceRowNumber,
        String itemKey,
        ObjectNode inputPayload,
        ObjectNode oraclePayload,
        String inputSha256,
        String oracleSha256
    ) {
        public CommittableRow {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(importJobId, "importJobId");
            if (sourceRowNumber < 1 || sourceRowNumber > 100_000) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_COMMIT_ROW_NUMBER_INVALID"
                );
            }
            itemKey = requiredText(itemKey, "itemKey", 160);
            if (inputPayload == null || !inputPayload.isObject()
                || oraclePayload == null || !oraclePayload.isObject()) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_COMMIT_ROW_PAYLOAD_INVALID"
                );
            }
            inputSha256 = hash(inputSha256, "inputSha256");
            oracleSha256 = hash(oracleSha256, "oracleSha256");
        }
    }

    enum ValidationStatus {
        VALID,
        INVALID
    }

    record ImportJob(
        UUID importJobId,
        UUID projectId,
        UUID datasetId,
        long baseRevision,
        Long committedRevision,
        String status,
        long sourceSizeBytes,
        String sourceSha256,
        long stagedRowCount,
        long validRowCount,
        long invalidRowCount,
        String failureCode,
        String failureReportSha256,
        Instant createdAt,
        Instant completedAt
    ) {
        public ImportJob {
            Objects.requireNonNull(importJobId, "importJobId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            if (baseRevision < 1
                || (committedRevision != null
                    && committedRevision <= baseRevision)
                || sourceSizeBytes < 1
                || stagedRowCount < 0 || validRowCount < 0
                || invalidRowCount < 0
                || validRowCount + invalidRowCount > stagedRowCount) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_JOB_PROJECTION_INVALID"
                );
            }
            status = code(status, "status");
            sourceSha256 = hash(sourceSha256, "sourceSha256");
            failureCode = failureCode == null
                ? null
                : code(failureCode, "failureCode");
            failureReportSha256 = failureReportSha256 == null
                ? null
                : hash(failureReportSha256, "failureReportSha256");
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    record FailureRow(
        int sourceRowNumber,
        String failureCode,
        String failurePath
    ) {
        public FailureRow {
            if (sourceRowNumber < 1 || sourceRowNumber > 100_000) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_IMPORT_FAILURE_ROW_INVALID"
                );
            }
            failureCode = code(failureCode, "failureCode");
            failurePath = path(failurePath);
        }
    }

    Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{2,119}");
    Pattern PATH = Pattern.compile("[A-Za-z][A-Za-z0-9_.\\[\\]-]{0,239}");

    private static String requiredText(String value, String field, int maxLength) {
        String normalized = nullableText(value, field, maxLength);
        if (normalized == null) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_IMPORT_" + field.toUpperCase() + "_REQUIRED"
            );
        }
        return normalized;
    }

    private static String nullableText(String value, String field, int maxLength) {
        if (value == null) {
            return null;
        }
        if (value.isBlank() || value.length() > maxLength
            || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_IMPORT_" + field.toUpperCase() + "_INVALID"
            );
        }
        return value;
    }

    private static String hash(String value, String field) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_IMPORT_" + field.toUpperCase() + "_INVALID"
            );
        }
        return value;
    }

    private static String code(String value, String field) {
        if (value == null || !CODE.matcher(value).matches()) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_IMPORT_" + field.toUpperCase() + "_INVALID"
            );
        }
        return value;
    }

    private static String path(String value) {
        if (value == null || !PATH.matcher(value).matches()) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_IMPORT_FAILURE_PATH_INVALID"
            );
        }
        return value;
    }
}
