package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.AnnotationPilotStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.RunSlotStatus;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Durable authority for exact CALIBRATION pilot replay and aggregation. */
public interface PushEvaluatorQualityPilotPort {

    record CalibrationRevision(
        UUID datasetId,
        UUID revisionId,
        String contentHash,
        String itemLineageDigest,
        int itemCount
    ) {
    }

    record Pilot(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        ComparisonType mode,
        UUID policyVersionId,
        String policyContentHash,
        JsonNode policy,
        CalibrationRevision revision,
        UUID profilePublicationId,
        EvaluatorVersionRef baseline,
        EvaluatorVersionRef candidate,
        double designEffect,
        double expectedUsableFraction,
        int simulationReplications,
        long deterministicSeed,
        AnnotationPilotStatus status,
        JsonNode readySnapshot,
        String snapshotHash,
        String sampleSizeMethod,
        Integer targetSize,
        Integer observedSize,
        Integer remainingSize,
        String requestFingerprint,
        long aggregateRevision,
        String failureCode,
        String createdBy,
        UUID correlationId,
        Instant createdAt,
        Instant updatedAt,
        Instant readyAt
    ) {
    }

    record SlotSeed(
        UUID id,
        ComparisonSide side,
        EvaluatorVersionRef version,
        String requestFingerprint,
        String idempotencyKeyHash
    ) {
    }

    record CreatePilot(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        ComparisonType mode,
        UUID policyVersionId,
        String policyContentHash,
        CalibrationRevision revision,
        UUID profilePublicationId,
        EvaluatorVersionRef baseline,
        EvaluatorVersionRef candidate,
        double designEffect,
        double expectedUsableFraction,
        int simulationReplications,
        long deterministicSeed,
        String requestFingerprint,
        String idempotencyKeyHash,
        String actorId,
        UUID correlationId,
        List<SlotSeed> slots,
        Instant now
    ) {
        public CreatePilot {
            slots = List.copyOf(slots);
        }
    }

    record PilotSlot(
        UUID id,
        UUID pilotId,
        UUID projectId,
        String evaluatorCode,
        ComparisonSide side,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID profilePublicationId,
        EvaluatorVersionRef version,
        String requestFingerprint,
        String idempotencyKeyHash,
        RunSlotStatus status,
        UUID testRunId,
        UUID runProfilePublicationId,
        String leaseOwner,
        Instant leaseExpiresAt,
        long fencingToken,
        long aggregateRevision,
        int attempt,
        String failureCode
    ) {
    }

    record EvidenceRow(
        UUID revisionItemId,
        String stratum,
        JsonNode oracleSnapshot,
        String baselineStatus,
        JsonNode baselinePrediction,
        String baselineErrorCode,
        String candidateStatus,
        JsonNode candidatePrediction,
        String candidateErrorCode
    ) {
    }

    record ReadyPilot(
        UUID pilotId,
        long expectedRevision,
        JsonNode snapshot,
        String snapshotHash,
        String sampleSizeMethod,
        int targetSize,
        int observedSize,
        int remainingSize,
        String workerId,
        Instant now
    ) {
    }

    Mono<CalibrationRevision> findCalibrationRevision(
        UUID projectId,
        UUID datasetId,
        UUID revisionId
    );

    Flux<Pilot> list(UUID projectId, String evaluatorCode);

    Mono<Pilot> find(UUID projectId, UUID pilotId);

    Mono<Pilot> create(CreatePilot command);

    Mono<PilotSlot> claimNextReserved(
        String workerId,
        Instant now,
        Duration lease
    );

    Mono<PilotSlot> bindRun(
        UUID slotId,
        long fencingToken,
        String workerId,
        UUID runId,
        Instant now
    );

    Mono<PilotSlot> failLaunch(
        UUID slotId,
        long fencingToken,
        String workerId,
        String failureCode,
        Instant now
    );

    Mono<PilotSlot> refreshNextActiveSlot(Instant now);

    Flux<PilotSlot> slots(UUID pilotId);

    Mono<Pilot> findNextAggregating();

    Flux<EvidenceRow> loadEvidence(UUID pilotId, ComparisonType mode);

    Mono<Pilot> markReady(ReadyPilot ready);

    Mono<Pilot> failAggregation(
        UUID pilotId,
        long expectedRevision,
        String failureCode,
        String workerId,
        Instant now
    );
}
