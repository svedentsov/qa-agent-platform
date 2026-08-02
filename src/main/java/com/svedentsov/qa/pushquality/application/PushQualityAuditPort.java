package com.svedentsov.qa.pushquality.application;

import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.ExportType;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.CommandType;
import com.svedentsov.qa.pushquality.domain.PushRowEvaluationContracts.EvaluationMode;
import com.svedentsov.qa.pushquality.application.port.audit.PushExportAuditPort;
import com.svedentsov.qa.pushquality.application.port.audit.PushRowEvaluationAuditPort;
import com.svedentsov.qa.pushquality.application.port.audit.PushRunAuditPort;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.port.audit.PushAuditContractPolicy.*;

/**
 * Typed, privacy-minimal boundary for Push Quality canonical Audit events.
 *
 * <p>The commands deliberately expose no filename, idempotency key, download
 * token, artifact locator, recipient identity, push text or exception.</p>
 */
public interface PushQualityAuditPort extends
        PushRunAuditPort,
        PushRowEvaluationAuditPort,
        PushExportAuditPort {

    int MAX_SOURCE_BYTES = 10 * 1024 * 1024;
    int MAX_ROWS = 100_000;
    int MAX_COLUMNS = 128;

    enum ExportCompletionActor {
        HUMAN_REQUEST,
        WORKER
    }

    sealed interface ExportCompletionContext
            permits HumanRequest, Worker {

        ExportCompletionActor actor();
    }

    record HumanRequest() implements ExportCompletionContext {

        @Override
        public ExportCompletionActor actor() {
            return ExportCompletionActor.HUMAN_REQUEST;
        }
    }

    record Worker(String humanInitiatorId)
            implements ExportCompletionContext {

        public Worker {
            humanInitiatorId = stableIdentity(
                    humanInitiatorId,
                    "humanInitiatorId"
            );
        }

        @Override
        public ExportCompletionActor actor() {
            return ExportCompletionActor.WORKER;
        }
    }

    record UploadCompleted(
            UUID projectId,
            UUID runId,
            Instant occurredAt,
            String sourceSha256,
            long sourceBytes
    ) {

        public UploadCompleted {
            requireCoordinates(projectId, runId, occurredAt);
            sourceSha256 = sha256(sourceSha256, "sourceSha256");
            if (sourceBytes < 1 || sourceBytes > MAX_SOURCE_BYTES) {
                throw new IllegalArgumentException(
                        "sourceBytes must be between 1 and " + MAX_SOURCE_BYTES
                );
            }
        }
    }

    record PreflightCompleted(
            UUID projectId,
            UUID runId,
            Instant occurredAt,
            PreflightStatus preflightStatus,
            boolean startAllowed,
            int rowCount,
            int columnCount
    ) {

        public PreflightCompleted {
            requireCoordinates(projectId, runId, occurredAt);
            preflightStatus = Objects.requireNonNull(
                    preflightStatus,
                    "preflightStatus"
            );
            if (startAllowed != (preflightStatus == PreflightStatus.READY)) {
                throw new IllegalArgumentException(
                        "startAllowed must match the completed preflight status"
                );
            }
            positiveBounded(rowCount, MAX_ROWS, "rowCount");
            positiveBounded(columnCount, MAX_COLUMNS, "columnCount");
        }
    }

    record PreflightFailed(
            UUID projectId,
            UUID runId,
            Instant occurredAt,
            String failureCode
    ) {

        public PreflightFailed {
            requireCoordinates(projectId, runId, occurredAt);
            failureCode = machineCode(failureCode, "failureCode");
        }
    }

    record EvaluationStarted(
            UUID projectId,
            UUID runId,
            Instant occurredAt,
            RunType runType,
            int profileVersion,
            String configFingerprint,
            String inputSnapshotHash,
            UUID approvalId
    ) {

        public EvaluationStarted {
            requireCoordinates(projectId, runId, occurredAt);
            runType = Objects.requireNonNull(runType, "runType");
            if (profileVersion < 1) {
                throw new IllegalArgumentException(
                        "profileVersion must be positive"
                );
            }
            configFingerprint = sha256(
                    configFingerprint,
                    "configFingerprint"
            );
            inputSnapshotHash = sha256(
                    inputSnapshotHash,
                    "inputSnapshotHash"
            );
            approvalId = Objects.requireNonNull(approvalId, "approvalId");
        }
    }

    record RowEvaluationWorker(String humanInitiatorId) {

        public RowEvaluationWorker {
            humanInitiatorId = stableIdentity(
                    humanInitiatorId,
                    "humanInitiatorId"
            );
        }
    }

    record RowEvaluationStarted(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            UUID commandId,
            Instant occurredAt,
            EvaluationMode evaluationMode,
            SemanticCachePolicy semanticCachePolicy,
            int revisionNumber,
            UUID parentRowEvaluationId,
            UUID attemptId,
            String contentHash,
            String reasonReference,
            RowEvaluationStatus previousStatus,
            RowEvaluationStatus newStatus,
            boolean contributesToBatchVerdict
    ) {

        public RowEvaluationStarted {
            requireRowCoordinates(
                    projectId,
                    runId,
                    rowEvaluationId,
                    commandId,
                    occurredAt
            );
            evaluationMode = Objects.requireNonNull(
                    evaluationMode,
                    "evaluationMode"
            );
            semanticCachePolicy = Objects.requireNonNull(
                    semanticCachePolicy,
                    "semanticCachePolicy"
            );
            positive(revisionNumber, "revisionNumber");
            parentRowEvaluationId = Objects.requireNonNull(
                    parentRowEvaluationId,
                    "parentRowEvaluationId"
            );
            if (rowEvaluationId.equals(parentRowEvaluationId)) {
                throw new IllegalArgumentException(
                        "parentRowEvaluationId must identify the parent"
                );
            }
            attemptId = Objects.requireNonNull(attemptId, "attemptId");
            contentHash = sha256(contentHash, "contentHash");
            reasonReference = validateReasonReference(reasonReference);
            requireTransition(
                    previousStatus,
                    RowEvaluationStatus.COMPLETED,
                    newStatus,
                    RowEvaluationStatus.QUEUED,
                    contributesToBatchVerdict
            );
        }
    }

    record RowEvaluationRetryRequested(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            UUID commandId,
            Instant occurredAt,
            CommandType retryType,
            int attemptNumber,
            UUID attemptId,
            RowEvaluationStatus previousStatus,
            RowEvaluationStatus newStatus,
            boolean contributesToBatchVerdict
    ) {

        public RowEvaluationRetryRequested {
            requireRowCoordinates(
                    projectId,
                    runId,
                    rowEvaluationId,
                    commandId,
                    occurredAt
            );
            retryType = Objects.requireNonNull(retryType, "retryType");
            if (retryType != CommandType.TECHNICAL_RETRY) {
                throw new IllegalArgumentException(
                        "retryType must be TECHNICAL_RETRY"
                );
            }
            positive(attemptNumber, "attemptNumber");
            attemptId = Objects.requireNonNull(attemptId, "attemptId");
            requireTransition(
                    previousStatus,
                    RowEvaluationStatus.FAILED,
                    newStatus,
                    RowEvaluationStatus.QUEUED,
                    contributesToBatchVerdict
            );
        }
    }

    record RowEvaluationCompleted(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            UUID attemptId,
            Instant occurredAt,
            RowEvaluationWorker completionContext,
            EvaluationMode evaluationMode,
            int revisionNumber,
            int attemptNumber,
            RowEvaluationStatus previousStatus,
            RowEvaluationStatus newStatus,
            SemanticCachePolicy semanticCachePolicy,
            CacheStatus cacheStatus,
            String contentHash,
            String evaluationFingerprint,
            SemanticState semanticState,
            Verdict systemVerdict,
            BigDecimal qualityScore,
            boolean requiresHumanReview,
            boolean contributesToBatchVerdict
    ) {

        public RowEvaluationCompleted {
            requireRowCoordinates(
                    projectId,
                    runId,
                    rowEvaluationId,
                    attemptId,
                    occurredAt
            );
            completionContext = Objects.requireNonNull(
                    completionContext,
                    "completionContext"
            );
            evaluationMode = Objects.requireNonNull(
                    evaluationMode,
                    "evaluationMode"
            );
            positive(revisionNumber, "revisionNumber");
            positive(attemptNumber, "attemptNumber");
            requireTransition(
                    previousStatus,
                    RowEvaluationStatus.EVALUATING,
                    newStatus,
                    RowEvaluationStatus.COMPLETED,
                    contributesToBatchVerdict
            );
            semanticCachePolicy = Objects.requireNonNull(
                    semanticCachePolicy,
                    "semanticCachePolicy"
            );
            cacheStatus = Objects.requireNonNull(
                    cacheStatus,
                    "cacheStatus"
            );
            contentHash = sha256(contentHash, "contentHash");
            evaluationFingerprint = sha256(
                    evaluationFingerprint,
                    "evaluationFingerprint"
            );
            semanticState = Objects.requireNonNull(
                    semanticState,
                    "semanticState"
            );
            systemVerdict = Objects.requireNonNull(
                    systemVerdict,
                    "systemVerdict"
            );
            qualityScore = score(qualityScore, "qualityScore");
        }
    }

    record RowEvaluationFailed(
            UUID projectId,
            UUID runId,
            UUID rowEvaluationId,
            UUID attemptId,
            Instant occurredAt,
            RowEvaluationWorker completionContext,
            EvaluationMode evaluationMode,
            int revisionNumber,
            int attemptNumber,
            RowEvaluationStatus previousStatus,
            RowEvaluationStatus newStatus,
            SemanticCachePolicy semanticCachePolicy,
            CacheStatus cacheStatus,
            String contentHash,
            String failureCode,
            boolean contributesToBatchVerdict
    ) {

        public RowEvaluationFailed {
            requireRowCoordinates(
                    projectId,
                    runId,
                    rowEvaluationId,
                    attemptId,
                    occurredAt
            );
            completionContext = Objects.requireNonNull(
                    completionContext,
                    "completionContext"
            );
            evaluationMode = Objects.requireNonNull(
                    evaluationMode,
                    "evaluationMode"
            );
            positive(revisionNumber, "revisionNumber");
            positive(attemptNumber, "attemptNumber");
            requireTransition(
                    previousStatus,
                    RowEvaluationStatus.EVALUATING,
                    newStatus,
                    RowEvaluationStatus.FAILED,
                    contributesToBatchVerdict
            );
            semanticCachePolicy = Objects.requireNonNull(
                    semanticCachePolicy,
                    "semanticCachePolicy"
            );
            cacheStatus = Objects.requireNonNull(
                    cacheStatus,
                    "cacheStatus"
            );
            contentHash = sha256(contentHash, "contentHash");
            failureCode = machineCode(failureCode, "failureCode");
        }
    }

    record ExportRequested(
            UUID projectId,
            UUID runId,
            UUID exportId,
            Instant occurredAt,
            ExportType exportType,
            int selectionCount,
            String selectionFingerprint,
            String snapshotIdentity,
            String filterIdentity
    ) {

        public ExportRequested {
            requireExportCoordinates(
                    projectId,
                    runId,
                    exportId,
                    occurredAt
            );
            exportType = Objects.requireNonNull(exportType, "exportType");
            if (selectionCount < 0 || selectionCount > MAX_ROWS) {
                throw new IllegalArgumentException(
                        "selectionCount must be between 0 and " + MAX_ROWS
                );
            }
            if (exportType == ExportType.CORRECTED_CSV
                    && selectionCount == 0) {
                throw new IllegalArgumentException(
                        "Corrected export requires an explicit selection"
                );
            }
            selectionFingerprint = sha256(
                    selectionFingerprint,
                    "selectionFingerprint"
            );
            snapshotIdentity = machineCode(
                    snapshotIdentity,
                    "snapshotIdentity"
            );
            filterIdentity = machineCode(filterIdentity, "filterIdentity");
        }
    }

    record ExportCompleted(
            UUID projectId,
            UUID runId,
            UUID exportId,
            Instant occurredAt,
            ExportCompletionContext completionContext,
            ExportType exportType,
            String reportFingerprint,
            int rowCount,
            String manifestSchemaVersion,
            String csvSchemaVersion,
            String formulaEscapeVersion
    ) {

        public ExportCompleted {
            requireExportCoordinates(
                    projectId,
                    runId,
                    exportId,
                    occurredAt
            );
            completionContext = Objects.requireNonNull(
                    completionContext,
                    "completionContext"
            );
            exportType = Objects.requireNonNull(exportType, "exportType");
            reportFingerprint = sha256(
                    reportFingerprint,
                    "reportFingerprint"
            );
            positiveBounded(rowCount, MAX_ROWS, "rowCount");
            manifestSchemaVersion = versionId(
                    manifestSchemaVersion,
                    "manifestSchemaVersion"
            );
            csvSchemaVersion = versionId(
                    csvSchemaVersion,
                    "csvSchemaVersion"
            );
            formulaEscapeVersion = versionId(
                    formulaEscapeVersion,
                    "formulaEscapeVersion"
            );
        }
    }

}
