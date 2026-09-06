package com.svedentsov.qa.pushquality.domain;

import com.svedentsov.qa.pushquality.domain.PushEvaluatorExecutionContracts.ExecutionSummary;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Metadata-only mixed history; the profile-only execution V1 contract remains unchanged. */
public final class PushEvaluatorHistoryContracts {
    public static final String SCHEMA_VERSION = "push-evaluator-history-v1";
    public static final Set<String> PROFILE_STATUSES = Set.of("VALIDATING", "EVALUATING", "AGGREGATING", "COMPLETED", "FAILED", "CANCELLED");
    public static final Set<String> TEST_STATUSES = Set.of("PREPARING", "RUNNING", "CANCEL_REQUESTED", "COMPLETED", "PARTIAL", "FAILED", "CANCELLED");
    public enum EntryType { PROFILE, EVALUATOR_TEST }

    private PushEvaluatorHistoryContracts() { }

    public record DiagnosticSummary(UUID projectId, String evaluatorCode, UUID evaluatorVersionId, int evaluatorVersion,
        UUID runId, UUID datasetId, UUID datasetRevisionId, String datasetPurpose, String status, String sourceState,
        UUID parentRunId, int attempt, int totalRows, int queuedRows, int runningRows, int completedRows, int failedRows,
        int cancelledRows, Instant createdAt, Instant startedAt, Instant completedAt) {
        public DiagnosticSummary {
            Objects.requireNonNull(projectId); Objects.requireNonNull(evaluatorVersionId); Objects.requireNonNull(runId);
            Objects.requireNonNull(datasetId); Objects.requireNonNull(datasetRevisionId); Objects.requireNonNull(createdAt);
            evaluatorCode = PushGlobalEvaluatorContracts.evaluatorCode(evaluatorCode);
            if (evaluatorVersion < 1 || attempt < 1 || totalRows < 1 || totalRows > 20
                || queuedRows < 0 || runningRows < 0 || completedRows < 0 || failedRows < 0 || cancelledRows < 0
                || (long) queuedRows + runningRows + completedRows + failedRows + cancelledRows != totalRows
                || !TEST_STATUSES.contains(status) || !Set.of("REGRESSION", "CALIBRATION").contains(datasetPurpose)
                || !Set.of("AVAILABLE", "EXPIRED", "DELETED", "UNKNOWN").contains(sourceState)
                || (parentRunId == null) != (attempt == 1)
                || (Set.of("PREPARING", "RUNNING", "CANCEL_REQUESTED").contains(status)) != (completedAt == null)
                || startedAt != null && startedAt.isBefore(createdAt)
                || completedAt != null && completedAt.isBefore(createdAt)) {
                throw new IllegalArgumentException("Inconsistent diagnostic history metadata");
            }
        }
    }

    public record Entry(EntryType entryType, Instant occurredAt, UUID runId, UUID evaluatorVersionId,
        int evaluatorVersion, String status, ExecutionSummary profileExecution, DiagnosticSummary diagnosticRun) {
        public Entry {
            Objects.requireNonNull(entryType); Objects.requireNonNull(occurredAt); Objects.requireNonNull(runId);
            Objects.requireNonNull(evaluatorVersionId); Objects.requireNonNull(status);
            boolean profile = entryType == EntryType.PROFILE;
            if (profile != (profileExecution != null) || profile == (diagnosticRun != null)
                || !runId.equals(profile ? profileExecution.runId() : diagnosticRun.runId())
                || !evaluatorVersionId.equals(profile ? profileExecution.evaluatorVersionId() : diagnosticRun.evaluatorVersionId())
                || evaluatorVersion != (profile ? profileExecution.evaluatorVersion() : diagnosticRun.evaluatorVersion())
                || !status.equals(profile ? profileExecution.runStatus() : diagnosticRun.status())
                || !occurredAt.equals(profile ? profileExecution.startedAt() : diagnosticRun.createdAt())) {
                throw new IllegalArgumentException("History entry identity mismatch");
            }
        }
        public static Entry from(ExecutionSummary run) {
            return new Entry(EntryType.PROFILE, run.startedAt(), run.runId(), run.evaluatorVersionId(), run.evaluatorVersion(), run.runStatus(), run, null);
        }
        public static Entry from(DiagnosticSummary run) {
            return new Entry(EntryType.EVALUATOR_TEST, run.createdAt(), run.runId(), run.evaluatorVersionId(), run.evaluatorVersion(), run.status(), null, run);
        }
        public UUID projectId() { return profileExecution != null ? profileExecution.projectId() : diagnosticRun.projectId(); }
        public String evaluatorCode() { return profileExecution != null ? profileExecution.evaluatorCode() : diagnosticRun.evaluatorCode(); }
    }

    public record Page(String schemaVersion, UUID projectId, String evaluatorCode, List<Entry> items, String nextCursor, int limit) {
        public Page {
            items = List.copyOf(items);
            if (!SCHEMA_VERSION.equals(schemaVersion) || limit < 1 || limit > 100 || items.size() > limit
                || items.stream().anyMatch(entry -> !projectId.equals(entry.projectId()) || !evaluatorCode.equals(entry.evaluatorCode()))) {
                throw new IllegalArgumentException("Invalid evaluator history page");
            }
        }
    }
}
