package com.svedentsov.qa.pushquality.dataset.application;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface PushDatasetTestRunPort {

    Mono<DatasetRevision> createRevision(CreateRevisionCommand command);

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

    Mono<TestRun> createRun(CreateRunCommand command);

    Mono<Void> createExactBinding(ExactEvaluatorBinding binding);

    Mono<ExactEvaluatorBinding> findExactBinding(UUID projectId, UUID runId);

    Mono<TestRun> findRun(UUID projectId, UUID runId);

    Flux<TestRun> listRuns(UUID projectId, UUID datasetId);

    Mono<Map<String, Object>> loadRunPlan(UUID projectId, UUID runId);

    Flux<TestRunItem> listRunItems(UUID projectId, UUID runId);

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
