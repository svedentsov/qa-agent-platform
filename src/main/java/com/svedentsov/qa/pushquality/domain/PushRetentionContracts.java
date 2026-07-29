package com.svedentsov.qa.pushquality.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class PushRetentionContracts {

    public static final String POLICY_VERSION = "push-retention-v1";

    private PushRetentionContracts() {
    }

    public enum WorkType {
        DRAFT_SOURCE,
        TERMINAL_SOURCE,
        EXPORT_ARTIFACT,
        SEMANTIC_BATCH_INPUT,
        SEMANTIC_STAGE_RESULT,
        RUN_METADATA,
        EXPORT_METADATA
    }

    public enum WorkStatus {
        PENDING,
        CLAIMED,
        RETRY_WAIT,
        COMPLETED
    }

    public enum WorkPhase {
        DISCOVERED,
        SOURCE_EXPIRED,
        ARTIFACT_DELETED,
        RESOURCE_DELETED,
        METADATA_PURGED
    }

    public record SyncResult(
            int draftSources,
            int terminalSources,
            int exportArtifacts,
            int semanticBatchInputs,
            int semanticStageResults,
            int runMetadata,
            int exportMetadata
    ) {

        public SyncResult {
            if (draftSources < 0
                    || terminalSources < 0
                    || exportArtifacts < 0
                    || semanticBatchInputs < 0
                    || semanticStageResults < 0
                    || runMetadata < 0
                    || exportMetadata < 0) {
                throw new IllegalArgumentException(
                        "Retention sync counts cannot be negative"
                );
            }
        }

        public int total() {
            return draftSources
                    + terminalSources
                    + exportArtifacts
                    + semanticBatchInputs
                    + semanticStageResults
                    + runMetadata
                    + exportMetadata;
        }
    }

    public record ClaimedWork(
            UUID id,
            String policyVersion,
            WorkType workType,
            UUID projectId,
            UUID resourceId,
            UUID runId,
            UUID exportId,
            WorkPhase phase,
            long cursor,
            int attemptCount,
            String leaseOwner,
            UUID leaseToken,
            Instant leaseExpiresAt
    ) {

        public ClaimedWork {
            Objects.requireNonNull(id, "id");
            if (!POLICY_VERSION.equals(policyVersion)) {
                throw new IllegalArgumentException(
                        "Unsupported Push Quality retention policy"
                );
            }
            Objects.requireNonNull(workType, "workType");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(resourceId, "resourceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(phase, "phase");
            if (cursor < 0 || attemptCount < 1) {
                throw new IllegalArgumentException(
                        "Claimed retention work counters are invalid"
                );
            }
            if (leaseOwner == null || leaseOwner.isBlank()) {
                throw new IllegalArgumentException("leaseOwner is required");
            }
            Objects.requireNonNull(leaseToken, "leaseToken");
            Objects.requireNonNull(leaseExpiresAt, "leaseExpiresAt");
            boolean exportWork = workType == WorkType.EXPORT_ARTIFACT
                    || workType == WorkType.EXPORT_METADATA;
            if (exportWork != (exportId != null)) {
                throw new IllegalArgumentException(
                        "Retention work resource coordinates are invalid"
                );
            }
        }
    }

    public record ResourceCoordinates(
            UUID projectId,
            UUID resourceId,
            UUID runId,
            UUID exportId,
            WorkType workType,
            String artifactLocator,
            String resourceStatus,
            String runStatus,
            String sourceState,
            String failureCode,
            Instant dueAt,
            Instant databaseObservedAt
    ) {

        public ResourceCoordinates {
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(resourceId, "resourceId");
            Objects.requireNonNull(runId, "runId");
            Objects.requireNonNull(workType, "workType");
            Objects.requireNonNull(resourceStatus, "resourceStatus");
            Objects.requireNonNull(runStatus, "runStatus");
            Objects.requireNonNull(dueAt, "dueAt");
            Objects.requireNonNull(databaseObservedAt, "databaseObservedAt");
        }
    }

    public record NormalizedRowPage(
            List<UUID> rowIds,
            long nextCursor,
            boolean hasMore
    ) {

        public NormalizedRowPage {
            rowIds = List.copyOf(Objects.requireNonNull(rowIds, "rowIds"));
            if (rowIds.size() > 500 || nextCursor < 0) {
                throw new IllegalArgumentException(
                        "Normalized row cleanup page is invalid"
                );
            }
            rowIds.forEach(rowId -> Objects.requireNonNull(rowId, "rowId"));
        }
    }
}
