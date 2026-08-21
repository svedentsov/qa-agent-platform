package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Server-owned evidence and commands for closed Golden labeling waves.
 */
public interface PushGoldenReadinessPort {

    record ProgramContext(
        UUID id,
        UUID projectId,
        String status,
        long aggregateRevision,
        int expectedEvaluatorCount,
        int sourceItemCount,
        int targetIncrement,
        int maximumTarget,
        int minimumOraclePositive,
        int minimumOracleNegative,
        int minimumSliceSize,
        double minimumAgreementAlpha,
        double maximumAgreementCiHalfWidth
    ) {
    }

    record Observation(
        UUID planId,
        String evaluatorCode,
        long planRevision,
        int requiredTarget,
        int maximumTarget,
        UUID batchId,
        long batchRevision,
        String batchStatus,
        JsonNode outcomeMapping,
        JsonNode mandatorySliceFloors,
        UUID unitId,
        int ordinal,
        String assignmentState,
        String finalLabel,
        String reviewerALabel,
        String reviewerBLabel,
        JsonNode sliceCodes
    ) {
    }

    record EvaluatorAssessment(
        UUID planId,
        String evaluatorCode,
        long expectedPlanRevision,
        UUID batchId,
        long expectedBatchRevision,
        int requiredTarget,
        int labeledCount,
        int oraclePositiveCount,
        int oracleNegativeCount,
        int minimumSliceCount,
        Double agreementAlpha,
        Double agreementAlphaLower,
        Double agreementCiHalfWidth,
        String status,
        List<String> reasonCodes,
        JsonNode readinessSnapshot,
        String readinessHash
    ) {
        public EvaluatorAssessment {
            reasonCodes = List.copyOf(reasonCodes);
        }
    }

    record RecordAssessment(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt,
        int currentTarget,
        Integer nextTarget,
        String recommendation,
        List<EvaluatorAssessment> assessments
    ) {
        public RecordAssessment {
            assessments = List.copyOf(assessments);
        }
    }

    record AssessmentResult(
        UUID programId,
        UUID projectId,
        String status,
        int evaluatorCount,
        int readyCount,
        int insufficientCount,
        int currentTarget,
        Integer nextTarget,
        String recommendation,
        long aggregateRevision,
        Instant assessedAt,
        boolean idempotentReplay
    ) {
        public AssessmentResult replayed() {
            return new AssessmentResult(
                programId, projectId, status, evaluatorCount, readyCount,
                insufficientCount, currentTarget, nextTarget, recommendation,
                aggregateRevision, assessedAt, true
            );
        }
    }

    record ExpandWave(
        UUID eventId,
        UUID projectId,
        UUID programId,
        long expectedProgramRevision,
        String actorId,
        UUID actorUserId,
        String idempotencyKeyHash,
        String requestFingerprint,
        UUID correlationId,
        Instant occurredAt
    ) {
    }

    record ExpansionResult(
        UUID programId,
        UUID projectId,
        String status,
        int evaluatorCount,
        int previousTarget,
        int expandedTarget,
        int addedUnits,
        long aggregateRevision,
        Instant expandedAt,
        boolean idempotentReplay
    ) {
        public ExpansionResult replayed() {
            return new ExpansionResult(
                programId, projectId, status, evaluatorCount,
                previousTarget, expandedTarget, addedUnits,
                aggregateRevision, expandedAt, true
            );
        }
    }

    Mono<ProgramContext> findContext(UUID projectId, UUID programId);

    Flux<Observation> listObservations(UUID projectId, UUID programId);

    Mono<AssessmentResult> recordAssessment(RecordAssessment command);

    Mono<ExpansionResult> expandWave(ExpandWave command);
}
