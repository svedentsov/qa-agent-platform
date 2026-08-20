package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.DecisionSubtype;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.HumanVerdict;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.RecommendationStatus;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public interface PushEvaluatorQualityDecisionPort {

    record DecisionContext(
        UUID comparisonId,
        UUID projectId,
        String evaluatorCode,
        ComparisonStatus status,
        ComparisonType type,
        EvaluatorVersionRef candidate,
        UUID policyVersionId,
        RecommendationStatus recommendation,
        JsonNode recommendationReasons,
        String contentHash,
        long comparisonRevision,
        long baselineHeadRevisionAtCreation,
        long currentBaselineHeadRevision,
        Set<String> evidenceParticipants
    ) {
        public DecisionContext {
            evidenceParticipants = evidenceParticipants == null
                ? Set.of() : Set.copyOf(evidenceParticipants);
        }
    }

    record DecideCommand(
        UUID eventId,
        DecisionContext context,
        HumanVerdict verdict,
        DecisionSubtype subtype,
        String rationale,
        String actorId,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    record DecisionCommitted(
        UUID eventId,
        UUID comparisonId,
        HumanVerdict verdict,
        DecisionSubtype subtype,
        String actorId,
        String rationale,
        RecommendationStatus recommendation,
        String comparisonContentHash,
        long aggregateRevision,
        long baselineHeadRevision,
        long monotonicSequence,
        Instant committedAt
    ) {
    }

    record GoldenCommand(
        UUID eventId,
        UUID projectId,
        String evaluatorCode,
        EvaluatorVersionRef version,
        boolean pin,
        long expectedHeadRevision,
        String actorId,
        String rationale,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    record BaselineHead(
        UUID projectId,
        String evaluatorCode,
        EvaluatorVersionRef approved,
        UUID approvedDecisionId,
        EvaluatorVersionRef golden,
        long aggregateRevision,
        long monotonicSequence,
        String updatedBy,
        Instant updatedAt
    ) {
    }

    Mono<DecisionContext> context(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    );

    Mono<DecisionCommitted> decide(DecideCommand command);

    Mono<BaselineHead> golden(GoldenCommand command);

    Mono<BaselineHead> head(UUID projectId, String evaluatorCode);
}
