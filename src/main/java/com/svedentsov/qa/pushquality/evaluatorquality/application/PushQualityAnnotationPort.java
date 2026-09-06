package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.NormalizedContent;

import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.AnnotationBatchStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.AnnotationRole;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface PushQualityAnnotationPort {

    record Batch(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        UUID policyVersionId,
        UUID pilotSnapshotId,
        AnnotationBatchStatus status,
        Integer targetSize,
        int selectedSize,
        int adjudicatedSize,
        int disagreementCount,
        Integer remainingLabels,
        long aggregateRevision,
        UUID publishedDatasetId,
        UUID publishedRevisionId,
        UUID correctionOfBatchId,
        UUID correctionOfDatasetId,
        UUID correctionOfRevisionId,
        String correctionReason,
        Long samplingSeed,
        String pilotHash,
        String sampleSizeMethod,
        String retentionPolicyVersion,
        Instant rawContentRetentionUntil,
        boolean retentionHoldActive,
        String createdBy,
        Instant createdAt,
        Instant updatedAt
    ) {
    }

    record CreateCorrection(
        UUID id,
        UUID projectId,
        UUID sourceBatchId,
        UUID pilotSnapshotId,
        String reason,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    record CreateBatch(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        UUID pilotSnapshotId,
        String retentionPolicyVersion,
        Instant rawContentRetentionUntil,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    record FrameUnit(
        UUID sourceRunId,
        UUID sourceRowId,
        int sourceRowNumber,
        UUID originRowId,
        String frozenInputHash,
        String stratum,
        String samplingUnitId,
        String clusterId,
        String artifactLocator,
        @JsonIgnore NormalizedContent content
    ) {
        public FrameUnit(
            UUID sourceRunId,
            UUID sourceRowId,
            int sourceRowNumber,
            UUID originRowId,
            String frozenInputHash,
            String stratum,
            String samplingUnitId,
            String clusterId,
            String artifactLocator
        ) {
            this(sourceRunId, sourceRowId, sourceRowNumber, originRowId,
                frozenInputHash, stratum, samplingUnitId, clusterId,
                artifactLocator, null);
        }

        public FrameUnit withContent(NormalizedContent value) {
            return new FrameUnit(sourceRunId, sourceRowId, sourceRowNumber,
                originRowId, frozenInputHash, stratum, samplingUnitId,
                clusterId, artifactLocator, java.util.Objects.requireNonNull(value));
        }
    }

    record SelectedUnit(FrameUnit unit, double inclusionProbability, int ordinal) {
    }

    record ScreeningSlotSpec(
        String side,
        EvaluatorVersionRef version,
        String requestFingerprint,
        String idempotencyKeyHash
    ) {
    }

    record FreezeFrame(
        UUID projectId,
        UUID batchId,
        String evaluatorCode,
        UUID sourceRunId,
        UUID screeningDatasetId,
        UUID screeningRevisionId,
        UUID profilePublicationId,
        long samplingSeed,
        String frameSnapshotJson,
        String frameHash,
        List<FrameUnit> frame,
        List<ScreeningSlotSpec> slots,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
        public FreezeFrame {
            frame = List.copyOf(frame);
            slots = List.copyOf(slots);
        }
    }

    record ScreeningSlot(
        UUID id,
        UUID batchId,
        UUID projectId,
        String evaluatorCode,
        String side,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID profilePublicationId,
        EvaluatorVersionRef version,
        String requestFingerprint,
        String idempotencyKeyHash,
        String status,
        UUID testRunId,
        String leaseOwner,
        long fencingToken,
        long aggregateRevision,
        int attempt,
        String failureCode
    ) {
    }

    record BindScreeningRun(
        UUID projectId,
        UUID batchId,
        UUID slotId,
        UUID testRunId,
        long expectedRevision,
        long expectedFencingToken,
        Instant now
    ) {
    }

    record SelectSample(
        UUID projectId,
        UUID batchId,
        String evaluatorCode,
        String sampleManifestJson,
        String sampleHash,
        String designDigest,
        List<SelectedUnit> selected,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
        public SelectSample {
            selected = List.copyOf(selected);
        }
    }

    record ClaimAssignment(
        UUID projectId,
        UUID batchId,
        String actorId,
        boolean adjudicator,
        String leaseTokenHash,
        Duration leaseDuration,
        Instant now
    ) {
    }

    record Assignment(
        UUID assignmentId,
        UUID unitId,
        UUID batchId,
        UUID projectId,
        String evaluatorCode,
        AnnotationRole role,
        long aggregateRevision,
        String actorId,
        UUID sourceRunId,
        UUID sourceRowId,
        int ordinal,
        String artifactLocator,
        Instant leaseExpiresAt,
        int completedByActor,
        int totalInBatch
    ) {
    }

    record PrimaryVote(
        AnnotationRole role,
        String label,
        String rationale,
        Instant submittedAt
    ) {
    }

    record SubmitVote(
        UUID projectId,
        UUID unitId,
        String actorId,
        boolean adjudication,
        long expectedAssignmentRevision,
        String leaseTokenHash,
        String label,
        String rationale,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    record VoteResult(
        UUID voteId,
        UUID unitId,
        UUID batchId,
        AnnotationRole role,
        String label,
        String unitState,
        AnnotationBatchStatus batchStatus,
        long batchRevision,
        Instant submittedAt
    ) {
    }

    record MaterializedItem(
        UUID unitId,
        String itemName,
        String title,
        String body,
        String label
    ) {
    }

    record PublishableUnit(
        UUID unitId,
        UUID sourceRunId,
        UUID sourceRowId,
        int ordinal,
        String artifactLocator,
        String label
    ) {
    }

    record PublishRevision(
        UUID projectId,
        UUID batchId,
        UUID datasetId,
        UUID revisionId,
        List<MaterializedItem> items,
        String contentHash,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
        public PublishRevision {
            items = List.copyOf(items);
        }
    }

    Flux<Batch> list(UUID projectId);

    Mono<Batch> find(UUID projectId, UUID batchId);

    Mono<Batch> create(CreateBatch command);

    Mono<Batch> createCorrection(CreateCorrection command);

    Flux<FrameUnit> loadFrame(UUID projectId, UUID sourceRunId);

    Mono<Batch> freezeAndReserveScreening(FreezeFrame command);

    Flux<ScreeningSlot> screeningSlots(UUID projectId, UUID batchId);

    Mono<ScreeningSlot> bindScreeningRun(BindScreeningRun command);

    Mono<Batch> refreshScreening(UUID projectId, UUID batchId, Instant now);

    Flux<FrameUnit> loadScreenedFrame(UUID projectId, UUID batchId);

    Mono<Batch> selectSample(SelectSample command);

    Mono<Assignment> claim(ClaimAssignment command);

    Flux<PrimaryVote> primaryVotesForAdjudication(
        UUID projectId,
        UUID unitId,
        UUID assignmentId,
        String actorId,
        Instant now
    );

    Mono<VoteResult> submit(SubmitVote command);

    Flux<PublishableUnit> publishableUnits(UUID projectId, UUID batchId);

    Mono<Batch> publish(PublishRevision command);
}
