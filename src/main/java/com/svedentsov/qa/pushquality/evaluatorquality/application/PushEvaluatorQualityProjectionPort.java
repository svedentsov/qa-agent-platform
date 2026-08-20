package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.MetricEstimateV2;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Fenced outbox and immutable observation projection boundary. */
public interface PushEvaluatorQualityProjectionPort {

    record ClaimedEvent(
        UUID id,
        UUID runId,
        long runRevision,
        String eventFingerprint,
        long fencingToken,
        int attempts,
        String leaseOwner,
        Instant leaseExpiresAt
    ) {
    }

    record ProjectionContext(
        ClaimedEvent event,
        String runStatus,
        String runCreatedBy,
        boolean comparisonRun,
        boolean exactBinding,
        UUID comparisonId,
        UUID slotId,
        UUID projectId,
        String evaluatorCode,
        EvidenceSource source,
        ComparisonSide side,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID requestedProfilePublicationId,
        UUID actualProfilePublicationId,
        String executionPlanDigest,
        UUID evaluatorVersionId,
        int evaluatorVersionNumber,
        String artifactDigest,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest,
        String labelStatus,
        int labeledCount,
        int targetCount,
        int remainingCount,
        Double effectiveSampleSize,
        UUID annotationBatchId,
        JsonNode policy,
        Instant runCompletedAt
    ) {
    }

    record RawItem(
        UUID revisionItemId,
        int ordinal,
        String status,
        JsonNode itemSnapshot,
        JsonNode oracleSnapshot,
        JsonNode prediction,
        String errorCode,
        String stratum,
        String clusterId,
        Double inclusionProbability
    ) {
    }

    record UsageAttempt(
        UUID attemptId,
        UUID evaluatorVersionId,
        CostAttributionStatus attributionStatus,
        String allocationMethod,
        BigDecimal allocationFraction,
        int inputTokens,
        int outputTokens,
        long latencyMs,
        String provider,
        String model,
        String currency,
        boolean modelVerified,
        UUID rateCardVersionId,
        boolean rateCardVerified,
        BigDecimal inputTokenRate,
        BigDecimal outputTokenRate,
        Instant startedAt
    ) {
        public UsageAttempt {
            Objects.requireNonNull(attemptId, "attemptId");
            Objects.requireNonNull(evaluatorVersionId, "evaluatorVersionId");
            Objects.requireNonNull(attributionStatus, "attributionStatus");
            Objects.requireNonNull(startedAt, "startedAt");
            if (inputTokens < 0 || outputTokens < 0 || latencyMs < 0) {
                throw new IllegalArgumentException("usage counters are invalid");
            }
            boolean lineagePresent = provider != null
                || model != null || currency != null;
            if (lineagePresent && (provider == null || provider.isBlank()
                || model == null || model.isBlank()
                || currency == null || !currency.matches("[A-Z]{3}"))
                || !lineagePresent
                && attributionStatus != CostAttributionStatus.UNAVAILABLE
                || modelVerified && !lineagePresent) {
                throw new IllegalArgumentException(
                    "authoritative provider/model/currency are inconsistent"
                );
            }
            if (allocationFraction != null
                && (allocationFraction.signum() <= 0
                    || allocationFraction.compareTo(BigDecimal.ONE) > 0)) {
                throw new IllegalArgumentException(
                    "allocation fraction must be in (0,1]"
                );
            }
            boolean methodMissing = allocationMethod == null
                || allocationMethod.isBlank();
            if ((attributionStatus == CostAttributionStatus.EXACT
                && (allocationFraction == null
                    || allocationFraction.compareTo(BigDecimal.ONE) != 0
                    || methodMissing
                    || rateCardVersionId == null))
                || attributionStatus == CostAttributionStatus.ALLOCATED
                && (allocationFraction == null
                    || methodMissing
                    || rateCardVersionId == null)) {
                throw new IllegalArgumentException(
                    "attempt attribution shape is invalid"
                );
            }
        }
    }

    record ReviewerVote(
        UUID unitId,
        String reviewerRole,
        String label
    ) {
    }

    record UsageFact(
        UUID id,
        UUID attemptId,
        CostAttributionStatus attributionStatus,
        UUID rateCardVersionId,
        String allocationMethod,
        BigDecimal allocationFraction,
        Long inputTokens,
        Long outputTokens,
        Long cachedTokens,
        Long reasoningTokens,
        Long latencyMs,
        BigDecimal attributedCost,
        String provider,
        String model,
        String currency
    ) {
    }

    record ObservationProjection(
        UUID id,
        ProjectionContext context,
        String evidenceDigest,
        String sliceFingerprint,
        String configFingerprint,
        String technicalStatus,
        int eligibleRows,
        int evaluatedRows,
        int decidedRows,
        int missingRows,
        int errorRows,
        int abstainedRows,
        List<MetricEstimateV2> metrics,
        List<UsageFact> usageFacts,
        String projectorVersion,
        String calculatorVersion,
        String statisticalMethodVersion,
        String rngAlgorithmVersion,
        Instant createdAt
    ) {
        public ObservationProjection {
            metrics = metrics == null ? List.of() : List.copyOf(metrics);
            usageFacts = usageFacts == null
                ? List.of() : List.copyOf(usageFacts);
        }
    }

    Mono<ClaimedEvent> claimNext(
        String workerId,
        Instant now,
        Instant leaseExpiresAt
    );

    Mono<ProjectionContext> loadContext(ClaimedEvent event);

    Flux<RawItem> loadItems(ProjectionContext context);

    Flux<UsageAttempt> loadUsage(ProjectionContext context);

    Flux<ReviewerVote> loadReviewerVotes(ProjectionContext context);

    Mono<UUID> storeAndDeliver(
        ObservationProjection projection,
        String workerId,
        Instant now
    );

    Mono<Void> deliverIgnored(
        ClaimedEvent event,
        String workerId,
        Instant now
    );

    Mono<Void> fail(
        ClaimedEvent event,
        String workerId,
        String failureCode,
        Instant now,
        Instant retryAt
    );
}
