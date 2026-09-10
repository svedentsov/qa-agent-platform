package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;

public interface PushDatasetTestRunPort {

    record GoldenWorkingTarget(
        UUID programId,
        UUID profilePublicationId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        long goldenAggregateRevision
    ) {
    }

    Mono<GoldenWorkingTarget> findGoldenWorkingTarget(
        UUID projectId,
        UUID datasetId
    );

    Mono<DatasetRevision> createRevision(CreateRevisionCommand command);

    /**
     * Freeze the exact current ready-manifest item versions, including their
     * full temporal input and oracle payloads, into one immutable revision.
     */
    Mono<DatasetRevision> createReadyManifestRevision(
        CreateReadyManifestRevisionCommand command
    );

    Mono<DatasetRevision> attestContamination(
        ContaminationAttestationCommand command
    );

    Flux<DatasetRevision> listRevisions(UUID projectId, UUID datasetId);

    Mono<DatasetRevision> findRevision(
        UUID projectId,
        UUID datasetId,
        UUID revisionId
    );

    Flux<RevisionItemSnapshot> loadRevisionItems(UUID revisionId);

    Mono<Boolean> hasIndependentControlIsolation(UUID projectId, UUID datasetId,
        UUID revisionId, String contentHash, UUID profilePublicationId,
        String evaluatorCode, UUID evaluatorVersionId,
        int evaluatorVersionNumber, String bindingSha256);

    Mono<TestRun> createRun(CreateRunCommand command);

    Mono<TestRun> findRunByKey(UUID projectId, String actor, String keyHash);

    Mono<Provisioning> reserveProvisioning(UUID projectId, UUID runId, String sourceHash);

    Mono<Provisioning> findProvisioning(UUID projectId, UUID runId);

    <T> Mono<T> withProvisioningFence(UUID projectId, UUID runId, Function<Provisioning, Mono<T>> work);

    Mono<Provisioning> advanceProvisioning(Provisioning owner, String nextPhase, StartCommit start);

    record Provisioning(UUID projectId, UUID runId, UUID operationalRunId, String sourceHash,
        String startKey, String phase, long ownerEpoch, StartCommit start) { }

    Mono<Void> createExactBinding(ExactEvaluatorBinding binding);

    Mono<ExactEvaluatorBinding> findExactBinding(UUID projectId, UUID runId);

    Mono<TestRun> findRun(UUID projectId, UUID runId);

    Flux<TestRun> listRuns(UUID projectId, UUID datasetId);

    Mono<Map<String, Object>> loadRunPlan(UUID projectId, UUID runId);

    /** Requires an existing native owner and immutable proof that the previous control never dispatched. */
    Mono<NativeControlRecovery> requireNativeControlRecovery(UUID projectId, UUID controlId);

    record NativeControlRecovery(UUID previousRunId, UUID revisionId, String proofHash) { }

    Flux<TestRunItem> listRunItems(UUID projectId, UUID runId);

    /**
     * Exact persisted Golden evaluator lineage for one dataset item. The
     * repository must return no value for a missing or non-Golden lineage and
     * must fail closed when more than one persisted attempt matches.
     */
    Mono<GoldenEvaluatorTraceBinding> findGoldenEvaluatorTraceBinding(
        UUID projectId,
        UUID runId,
        UUID itemId,
        String evaluatorCode
    );

    /** Bind immutable test provenance before the operational draft can be queued. */
    Mono<Void> bindOperationalDraft(UUID projectId, UUID runId, long expectedRevision, UUID operationalRunId);

    Mono<TestRun> attachOperationalRun(
        UUID projectId,
        UUID runId,
        long expectedRevision,
        UUID operationalRunId,
        Instant startedAt
    );

    Flux<TestRun> findActiveRuns(int limit);

    Mono<OperationalRunSnapshot> loadOperationalRun(UUID operationalRunId);

    Flux<OperationalItemResult> loadOperationalItems(UUID operationalRunId);

    Mono<TestRun> completeRun(CompleteRunCommand command);

    Mono<TestRun> failRun(
        UUID projectId,
        UUID runId,
        long expectedRevision,
        String failureCode,
        Instant completedAt
    );

    Mono<TestSuite> createSuite(CreateSuiteCommand command);

    Mono<TestSuite> findSuite(UUID projectId, UUID suiteId);

    Flux<TestSuite> findActiveSuites(int limit);

    Mono<TestSuite> refreshSuite(UUID projectId, UUID suiteId, Instant now);

    record RevisionItemSnapshot(
        UUID itemId,
        int ordinal,
        long itemRevision,
        String name,
        PushInput input,
        Oracle oracle,
        LabelStatus labelStatus
    ) {
    }

    record CreateRevisionCommand(
        UUID id,
        UUID projectId,
        UUID datasetId,
        long expectedDatasetRevision,
        String contentSha256,
        String actor,
        Instant now
    ) {
    }

    record CreateReadyManifestRevisionCommand(
        UUID id,
        UUID projectId,
        UUID datasetId,
        long expectedDatasetRevision,
        String actor,
        Instant now
    ) {
    }

    record ContaminationAttestationCommand(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        ContaminationStatus targetStatus,
        String reasonCode,
        String rationale,
        String actor,
        String requestHash,
        String idempotencyKeyHash,
        Instant now
    ) {
    }

    record CreateRunCommand(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID suiteId,
        UUID parentRunId,
        UUID profilePublicationId,
        UUID profileId,
        long profileVersion,
        String executionPlanDigest,
        Map<String, Object> runPlan,
        String requestFingerprint,
        String idempotencyKeyHash,
        int attempt,
        String actor,
        Instant now
    ) {
    }

    record ExactEvaluatorBinding(
        UUID runId,
        UUID projectId,
        UUID datasetId,
        UUID datasetRevisionId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String artifactDigest,
        String outputSchemaDigest,
        String bindingFingerprint,
        Instant createdAt
    ) {
    }

    record EvaluatorOutput(
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersion,
        String status,
        String outcomeCode,
        Double score,
        String errorCode,
        List<String> findingCodes
    ) {
        public EvaluatorOutput {
            findingCodes = findingCodes == null ? List.of() : List.copyOf(findingCodes);
        }
    }

    record OperationalRunSnapshot(
        UUID runId,
        String status,
        String failureCode,
        int totalRows,
        int processedRows,
        Instant completedAt
    ) {
    }

    record OperationalItemResult(
        int ordinal,
        UUID itemId,
        String systemVerdict,
        String semanticState,
        List<EvaluatorOutput> evaluators,
        String failureCode,
        Instant completedAt
    ) {
        public OperationalItemResult {
            evaluators = evaluators == null ? List.of() : List.copyOf(evaluators);
        }
    }

    record GoldenEvaluatorTraceBinding(
        UUID projectId,
        UUID testRunId,
        UUID itemId,
        UUID operationalRunId,
        UUID operationalRowId,
        UUID rowEvaluationId,
        UUID stageAttemptId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber
    ) {
    }

    record CompletedItem(
        UUID itemId,
        int ordinal,
        ItemStatus status,
        Map<String, com.svedentsov.qa.pushquality.dataset.domain
            .PushDatasetQualityContracts.Prediction> predictions,
        Map<String, com.svedentsov.qa.pushquality.dataset.domain
            .PushDatasetQualityContracts.QualityMetrics> quality,
        String errorCode,
        Instant completedAt
    ) {
    }

    record CompleteRunCommand(
        UUID projectId,
        UUID runId,
        long expectedRevision,
        RunStatus status,
        RunMetrics metrics,
        List<CompletedItem> items,
        Instant completedAt
    ) {
    }

    record CreateSuiteCommand(
        UUID id,
        UUID projectId,
        String name,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actor,
        Instant now
    ) {
    }
}
