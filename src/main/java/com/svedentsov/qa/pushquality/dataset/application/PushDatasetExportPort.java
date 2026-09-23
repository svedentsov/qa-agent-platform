package com.svedentsov.qa.pushquality.dataset.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.iam.security.AuthorizationResourceScope;
import com.svedentsov.qa.iam.security.BackgroundAuthorizationSnapshot;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort.QueueSnapshot;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Durable PostgreSQL-only metadata for a dataset export.
 *
 * <p>The port deliberately stores a normalized query specification and safe
 * artifact facts, but never exposes those fields through the public job
 * projection.  The later bounded worker owns processing pending jobs; this
 * boundary does not provide a second execution mechanism.</p>
 */
public interface PushDatasetExportPort {

    Mono<CreateOrReplay> createOrReplay(NewExportJob job);

    Mono<ExportJob> findJob(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId
    );

    Mono<ExportJob> complete(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        ExportCompletion completion
    );

    Mono<ExportJob> fail(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        String failureCode,
        Instant completedAt
    );

    Mono<ClaimedExport> claimNext(
        String leaseOwner,
        Instant observedAt,
        Duration leaseDuration
    );

    Mono<Boolean> renewLease(
        ClaimedExport claimed,
        Instant observedAt,
        Duration leaseDuration
    );

    Mono<Boolean> complete(
        ClaimedExport claimed,
        ExportCompletion completion
    );

    Mono<Boolean> retry(
        ClaimedExport claimed,
        String failureCode,
        Duration retryDelay,
        Instant observedAt
    );

    Mono<Boolean> fail(
        ClaimedExport claimed,
        String failureCode,
        Instant observedAt
    );

    Mono<QueueSnapshot> queueSnapshot();

    enum ExportFormat {
        CSV,
        JSON
    }

    enum OracleProfile {
        REDACTED,
        PRIVILEGED
    }

    enum ExportStatus {
        PENDING,
        RUNNING,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    record NewExportJob(
        UUID projectId,
        UUID datasetId,
        UUID exportJobId,
        long resolvedRevision,
        ExportFormat format,
        OracleProfile oracleProfile,
        String queryFingerprint,
        JsonNode querySpec,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actor,
        ExportStatus initialStatus,
        Instant createdAt,
        Instant retentionExpiresAt,
        WorkerAuthorization workerAuthorization
    ) {
        public NewExportJob {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(exportJobId, "exportJobId");
            if (resolvedRevision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_REVISION_INVALID"
                );
            }
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(oracleProfile, "oracleProfile");
            queryFingerprint = hash(queryFingerprint, "queryFingerprint");
            if (querySpec == null || !querySpec.isObject()) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID"
                );
            }
            querySpec = querySpec.deepCopy();
            requestFingerprint = hash(
                requestFingerprint,
                "requestFingerprint"
            );
            idempotencyKeyHash = hash(
                idempotencyKeyHash,
                "idempotencyKeyHash"
            );
            actor = text(actor, "actor", 255);
            if (initialStatus != ExportStatus.PENDING
                && initialStatus != ExportStatus.RUNNING) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_INITIAL_STATUS_INVALID"
                );
            }
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(retentionExpiresAt, "retentionExpiresAt");
            if (!retentionExpiresAt.isAfter(createdAt)
                || retentionExpiresAt.isAfter(createdAt.plusSeconds(86_400))) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_RETENTION_INVALID"
                );
            }
            if (initialStatus == ExportStatus.PENDING) {
                if (workerAuthorization == null) {
                    throw new IllegalArgumentException(
                        "PUSH_DATASET_EXPORT_WORKER_AUTHORIZATION_REQUIRED"
                    );
                }
                workerAuthorization.requireFor(projectId, oracleProfile);
            } else if (workerAuthorization != null) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_SYNC_AUTHORIZATION_INVALID"
                );
            }
        }
    }

    record CreateOrReplay(
        ExportJob job,
        boolean newlyCreated,
        boolean requestMatches
    ) {
        public CreateOrReplay {
            Objects.requireNonNull(job, "job");
            if (newlyCreated && !requestMatches) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_IDEMPOTENCY_RESULT_INVALID"
                );
            }
        }
    }

    record ClaimedExport(
        ExportJob job,
        String leaseOwner,
        UUID leaseToken,
        int attemptCount
    ) {
        public ClaimedExport {
            Objects.requireNonNull(job, "job");
            leaseOwner = text(leaseOwner, "leaseOwner", 255);
            Objects.requireNonNull(leaseToken, "leaseToken");
            if (attemptCount < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_ATTEMPT_INVALID"
                );
            }
        }
    }

    record ExportCompletion(
        int exportedRowCount,
        String artifactSha256,
        long artifactSizeBytes,
        String manifestSha256,
        Instant completedAt
    ) {
        public ExportCompletion {
            if (exportedRowCount < 0 || artifactSizeBytes < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_COMPLETION_INVALID"
                );
            }
            artifactSha256 = hash(artifactSha256, "artifactSha256");
            manifestSha256 = hash(manifestSha256, "manifestSha256");
            Objects.requireNonNull(completedAt, "completedAt");
        }
    }

    record ExportJob(
        UUID exportJobId,
        UUID projectId,
        UUID datasetId,
        long resolvedRevision,
        ExportFormat format,
        OracleProfile oracleProfile,
        String queryFingerprint,
        JsonNode querySpec,
        String exportContractVersion,
        ExportStatus status,
        Integer exportedRowCount,
        String artifactSha256,
        Long artifactSizeBytes,
        String manifestSha256,
        String failureCode,
        Instant createdAt,
        Instant completedAt,
        Instant retentionExpiresAt,
        WorkerAuthorization workerAuthorization
    ) {
        public ExportJob {
            Objects.requireNonNull(exportJobId, "exportJobId");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(datasetId, "datasetId");
            if (resolvedRevision < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_JOB_INVALID"
                );
            }
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(oracleProfile, "oracleProfile");
            queryFingerprint = hash(queryFingerprint, "queryFingerprint");
            if (querySpec == null || !querySpec.isObject()) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_QUERY_SPEC_INVALID"
                );
            }
            querySpec = querySpec.deepCopy();
            exportContractVersion = text(
                exportContractVersion,
                "exportContractVersion",
                120
            );
            Objects.requireNonNull(status, "status");
            if (exportedRowCount != null && exportedRowCount < 0
                || artifactSizeBytes != null && artifactSizeBytes < 1) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_JOB_INVALID"
                );
            }
            if (artifactSha256 != null) {
                artifactSha256 = hash(artifactSha256, "artifactSha256");
            }
            if (manifestSha256 != null) {
                manifestSha256 = hash(manifestSha256, "manifestSha256");
            }
            failureCode = failureCode == null
                ? null
                : text(failureCode, "failureCode", 120);
            Objects.requireNonNull(createdAt, "createdAt");
            Objects.requireNonNull(retentionExpiresAt, "retentionExpiresAt");
            if (!retentionExpiresAt.isAfter(createdAt)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_RETENTION_INVALID"
                );
            }
            if (status == ExportStatus.COMPLETED
                && (exportedRowCount == null
                    || artifactSha256 == null
                    || artifactSizeBytes == null
                    || manifestSha256 == null
                    || completedAt == null)) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_COMPLETED_JOB_INVALID"
                );
            }
            if (workerAuthorization != null) {
                workerAuthorization.requireFor(projectId, oracleProfile);
            }
            if (status == ExportStatus.PENDING
                && workerAuthorization == null) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_WORKER_AUTHORIZATION_REQUIRED"
                );
            }
        }
    }

    /**
     * Durable, non-authoritative local-IAM evidence required for a detached
     * export. Every effect is revalidated through BackgroundAuthorizationService.
     */
    record WorkerAuthorization(
        BackgroundAuthorizationSnapshot readAuthorization,
        BackgroundAuthorizationSnapshot oracleAuthorization
    ) {

        public WorkerAuthorization {
            Objects.requireNonNull(readAuthorization, "readAuthorization");
        }

        public void requireFor(
            UUID projectId,
            OracleProfile oracleProfile
        ) {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(oracleProfile, "oracleProfile");
            require(
                readAuthorization,
                projectId,
                "PUSH_QUALITY_DATASET_READ"
            );
            if (oracleProfile == OracleProfile.PRIVILEGED) {
                require(
                    Objects.requireNonNull(
                        oracleAuthorization,
                        "oracleAuthorization"
                    ),
                    projectId,
                    "PUSH_QUALITY_ORACLE_READ"
                );
                if (!readAuthorization.actorUserId().equals(
                    oracleAuthorization.actorUserId()
                )) {
                    throw new IllegalArgumentException(
                        "PUSH_DATASET_EXPORT_AUTHORIZATION_ACTOR_MISMATCH"
                    );
                }
            } else if (oracleAuthorization != null) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_REDACTED_AUTHORIZATION_INVALID"
                );
            }
        }

        private static void require(
            BackgroundAuthorizationSnapshot snapshot,
            UUID projectId,
            String permission
        ) {
            if (!permission.equals(snapshot.requiredPermission())
                || snapshot.resourceScope().kind()
                    != AuthorizationResourceScope.Kind.PROJECT
                || !projectId.toString().equals(
                    snapshot.resourceScope().identifier()
                )) {
                throw new IllegalArgumentException(
                    "PUSH_DATASET_EXPORT_AUTHORIZATION_SCOPE_INVALID"
                );
            }
        }
    }

    private static String hash(String value, String field) {
        String normalized = text(value, field, 64);
        if (!normalized.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_" + field.toUpperCase() + "_INVALID"
            );
        }
        return normalized;
    }

    private static String text(String value, String field, int maximumLength) {
        String normalized = Objects.requireNonNull(value, field).trim();
        if (normalized.isEmpty() || normalized.length() > maximumLength) {
            throw new IllegalArgumentException(
                "PUSH_DATASET_EXPORT_" + field.toUpperCase() + "_INVALID"
            );
        }
        return normalized;
    }
}
