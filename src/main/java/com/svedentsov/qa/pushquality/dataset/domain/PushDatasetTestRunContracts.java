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
        List<EvaluatorVersionSelection> evaluatorVersions
    ) {
        public LaunchRunRequest {
            evaluatorVersions = evaluatorVersions == null
                ? List.of()
                : List.copyOf(evaluatorVersions);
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

    public record RunMetrics(
        int completedItems,
        int failedItems,
        Map<String, QualityMetrics> evaluators
    ) {
        public RunMetrics {
            evaluators = evaluators == null ? Map.of() : Map.copyOf(evaluators);
        }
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
        Instant completedAt
    ) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record TestRunItem(
        UUID itemId,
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
                itemId, ordinal, name, input, status, Map.of(), Map.of(),
                null, true,
                startedAt, completedAt
            );
        }
    }

    public record SuiteDatasetSelection(
        UUID datasetId,
        UUID datasetRevisionId
    ) {
    }

    public record LaunchSuiteRequest(
        String name,
        UUID profilePublicationId,
        List<EvaluatorVersionSelection> evaluatorVersions,
        List<SuiteDatasetSelection> datasets
    ) {
        public LaunchSuiteRequest {
            evaluatorVersions = evaluatorVersions == null
                ? List.of()
                : List.copyOf(evaluatorVersions);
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
