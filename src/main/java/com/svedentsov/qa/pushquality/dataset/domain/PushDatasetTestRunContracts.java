package com.svedentsov.qa.pushquality.dataset.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetQualityContracts.QualityMetrics;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class PushDatasetTestRunContracts {

    private PushDatasetTestRunContracts() {
    }

    public enum RunStatus { PREPARING, RUNNING, COMPLETED, PARTIAL, FAILED }
    /** The immutable target chosen for a dataset run. */
    public enum RunTarget { PROFILE, EVALUATOR_VERSION }
    public enum ItemStatus { QUEUED, RUNNING, COMPLETED, FAILED }
    public enum SuiteStatus { PREPARING, RUNNING, COMPLETED, PARTIAL, FAILED }
    public enum ContaminationStatus { UNKNOWN, CLEAN, CONTAMINATED }

    public record DatasetRevision(
        UUID id,
        UUID projectId,
        UUID datasetId,
        long revisionNumber,
        long datasetRevision,
        PushDatasetContracts.DatasetPurpose purpose,
        int itemCount,
        String contentSha256,
        UUID sourceReadyManifestId,
        String sourceReadyManifestSha256,
        ContaminationStatus contaminationStatus,
        String contaminationReasonCode,
        String createdBy,
        Instant createdAt
    ) {
    }

    public record ContaminationAttestationRequest(
        ContaminationStatus targetStatus,
        String reasonCode,
        String rationale
    ) {
    }

    public record EvaluatorVersionSelection(
        String evaluatorCode,
        UUID evaluatorVersionId
    ) {
    }

    public record LaunchRunRequest(
        UUID datasetRevisionId,
        UUID profilePublicationId,
        List<EvaluatorVersionSelection> evaluatorVersionOverrides
    ) {
        public LaunchRunRequest {
            evaluatorVersionOverrides = evaluatorVersionOverrides == null
                ? List.of()
                : List.copyOf(evaluatorVersionOverrides);
        }
    }

    /** Internal approval-grade launch: selected version is inclusive and alone. */
    public record ExactSingleEvaluatorLaunchRequest(
        UUID datasetRevisionId,
        UUID profilePublicationId,
        EvaluatorVersionSelection evaluatorVersion
    ) {
        public ExactSingleEvaluatorLaunchRequest {
            java.util.Objects.requireNonNull(
                datasetRevisionId, "datasetRevisionId"
            );
            java.util.Objects.requireNonNull(
                profilePublicationId, "profilePublicationId"
            );
            java.util.Objects.requireNonNull(
                evaluatorVersion, "evaluatorVersion"
            );
        }
    }

    /**
     * Durable receipt for the first recertification gate of an editable Golden
     * working revision. Both the immutable snapshot and the exact evaluator run
     * are ordinary platform records stored in PostgreSQL.
     */
    public record GoldenWorkingEvaluation(
        UUID programId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        UUID profilePublicationId,
        DatasetRevision datasetRevision,
        TestRun testRun
    ) {
        public GoldenWorkingEvaluation {
            java.util.Objects.requireNonNull(programId, "programId");
            java.util.Objects.requireNonNull(evaluatorCode, "evaluatorCode");
            java.util.Objects.requireNonNull(
                evaluatorVersionId, "evaluatorVersionId"
            );
            java.util.Objects.requireNonNull(
                profilePublicationId, "profilePublicationId"
            );
            java.util.Objects.requireNonNull(
                datasetRevision, "datasetRevision"
            );
            java.util.Objects.requireNonNull(testRun, "testRun");
        }
    }

    public record RunMetrics(
        int completedItems,
        int failedItems,
        Map<String, QualityMetrics> evaluators
    ) {
        public RunMetrics {
            evaluators = evaluators == null ? Map.of() : Map.copyOf(evaluators);
        }
    }

    public record TestRunEvaluatorVersion(
        String evaluatorCode,
        UUID evaluatorVersionId,
        long evaluatorVersion
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TestRun(
        UUID id,
        UUID projectId,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID suiteId,
        UUID parentRunId,
        UUID operationalRunId,
        UUID profilePublicationId,
        UUID profileId,
        long profileVersion,
        String executionPlanDigest,
        List<TestRunEvaluatorVersion> evaluatorVersions,
        PushDatasetContracts.DatasetPurpose purpose,
        RunStatus status,
        long revision,
        int attempt,
        int itemCount,
        int completedItemCount,
        int failedItemCount,
        RunMetrics metrics,
        String failureCode,
        Instant createdAt,
        Instant startedAt,
        Instant updatedAt,
        Instant completedAt,
        RunTarget target
    ) {
        public TestRun {
            evaluatorVersions = evaluatorVersions == null
                ? List.of()
                : List.copyOf(evaluatorVersions);
            target = java.util.Objects.requireNonNull(target, "target");
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TestRunItem(
        UUID itemId,
        UUID operationalRowId,
        int ordinal,
        String name,
        PushDatasetContracts.PushInput input,
        ItemStatus status,
        Map<String, PushDatasetQualityContracts.Prediction> predictions,
        Map<String, QualityMetrics> quality,
        String errorCode,
        boolean detailsRedacted,
        Instant startedAt,
        Instant completedAt
    ) {
        public TestRunItem redact() {
            return new TestRunItem(
                itemId, null, ordinal, name, input, status, Map.of(), Map.of(),
                null, true,
                startedAt, completedAt
            );
        }
    }

    /**
     * Public projection for a dataset test-run item. The runtime keeps the
     * complete PushInput in the internal TestRunItem, while this response
     * exposes only the dataset value fields supported by the public API.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TestRunItemResponse(
        UUID itemId,
        UUID operationalRowId,
        int ordinal,
        String name,
        PushDatasetContracts.DatasetInput input,
        ItemStatus status,
        Map<String, PushDatasetQualityContracts.Prediction> predictions,
        Map<String, QualityMetrics> quality,
        String errorCode,
        boolean detailsRedacted,
        Instant startedAt,
        Instant completedAt
    ) {
    }

    public record SuiteDatasetSelection(
        UUID datasetId,
        UUID datasetRevisionId
    ) {
    }

    public record LaunchSuiteRequest(
        String name,
        UUID profilePublicationId,
        List<EvaluatorVersionSelection> evaluatorVersionOverrides,
        List<SuiteDatasetSelection> datasets
    ) {
        public LaunchSuiteRequest {
            evaluatorVersionOverrides = evaluatorVersionOverrides == null
                ? List.of()
                : List.copyOf(evaluatorVersionOverrides);
            datasets = datasets == null ? List.of() : List.copyOf(datasets);
        }
    }

    public record SuiteSummary(
        int totalRuns,
        int completedRuns,
        int failedRuns,
        int partialRuns
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TestSuite(
        UUID id,
        UUID projectId,
        String name,
        SuiteStatus status,
        long revision,
        SuiteSummary summary,
        String failureCode,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt,
        List<TestRun> runs
    ) {
        public TestSuite {
            runs = runs == null ? List.of() : List.copyOf(runs);
        }
    }
}
