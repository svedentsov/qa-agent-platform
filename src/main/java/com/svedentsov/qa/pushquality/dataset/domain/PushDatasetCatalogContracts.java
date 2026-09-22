package com.svedentsov.qa.pushquality.dataset.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetPurpose;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.DatasetStatus;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetSubjectContracts.VersionedSubjectSchema;

/**
 * The sole read contract for the dataset catalog.  A Golden aggregate keeps
 * its own aggregate id here; materialization and publication implementation
 * ids are deliberately not part of this public catalog surface.
 */
public final class PushDatasetCatalogContracts {

    private PushDatasetCatalogContracts() {
    }

    public record Catalog(
        UUID projectId,
        List<Entry> datasets,
        GoldenProgramProgress goldenProgramProgress
    ) {
        public Catalog {
            datasets = List.copyOf(datasets);
        }
    }

    public record Entry(
        UUID id,
        UUID projectId,
        String name,
        String description,
        DatasetPurpose purpose,
        String targetEvaluatorCode,
        UUID anchorEvaluatorVersionId,
        DatasetStatus status,
        long revision,
        long itemCount,
        long labeledItemCount,
        Instant createdAt,
        Instant updatedAt,
        GoldenMetadata golden,
        VersionedSubjectSchema subject
    ) {
    }

    /** Public detail projection with the schema required by the shared editor. */
    public record DatasetDetail(
        UUID id,
        UUID projectId,
        String name,
        String description,
        DatasetPurpose purpose,
        DatasetStatus status,
        long revision,
        long itemCount,
        long labeledItemCount,
        Instant createdAt,
        Instant updatedAt,
        VersionedSubjectSchema subject
    ) {
    }

    public record GoldenMetadata(
        UUID programId,
        String evaluatorCode,
        UUID anchorEvaluatorVersionId,
        int anchorEvaluatorVersionNumber,
        String lifecycleStage,
        Instant sourceCutoffAt,
        int sourceItemCount,
        int labeledItemCount,
        boolean readinessReady,
        boolean materialized,
        boolean published
    ) {
    }

    public record GoldenProgramProgress(
        UUID projectId,
        UUID programId,
        int published,
        int ready,
        int blocked,
        int inProgress,
        int total,
        boolean allPublished,
        String stage,
        String runStatus,
        int stageCompleted,
        int stageRequired,
        int sourceItemCount,
        int requiredSourceItemCount,
        int annotationUnitCount,
        int reviewVoteCount,
        int oracleCount,
        int readinessDatasetCount,
        int releaseCandidateCount,
        int completedControlCount,
        int failedControlCount,
        int publishedRevisionCount,
        String currentEvaluatorCode,
        Instant startedAt,
        Instant updatedAt,
        boolean activityFresh,
        int staleAfterSeconds,
        String failureCode
    ) {
    }
}
