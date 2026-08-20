package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.BaselineMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceRevisionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.TaskType;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

public interface PushEvaluatorQualityComparisonPort {

    record PreflightRequest(
        ComparisonType type,
        ComparisonPurpose purpose,
        BaselineMode baselineMode,
        String baselineId,
        UUID candidateVersionId,
        UUID policyVersionId,
        UUID goldenRevisionId,
        UUID productionRevisionId
    ) {
    }

    record PolicyResolution(
        UUID id,
        long version,
        String contentHash,
        boolean published,
        TaskType taskType,
        JsonNode policy
    ) {
    }

    enum ManualRunKind {
        OPERATIONAL_RUN,
        DATASET_TEST_RUN
    }

    /**
     * Typed identity for a manually selected run. A bare UUID is retained as
     * the V1 UI compatibility form and means an operational audit run; stored
     * preflights use the explicit kind-prefixed representation.
     */
    record ManualRunIdentity(ManualRunKind kind, UUID runId) {
        public ManualRunIdentity {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(runId, "runId");
        }

        public static ManualRunIdentity parse(String selector) {
            String value = Objects.requireNonNull(selector, "selector").trim();
            int separator = value.indexOf(':');
            if (separator < 0) {
                return new ManualRunIdentity(
                    ManualRunKind.OPERATIONAL_RUN, UUID.fromString(value)
                );
            }
            String kindCode = value.substring(0, separator).trim()
                .toUpperCase(Locale.ROOT);
            ManualRunKind kind = "MANUAL_RUN".equals(kindCode)
                ? ManualRunKind.OPERATIONAL_RUN
                : ManualRunKind.valueOf(kindCode);
            return new ManualRunIdentity(
                kind, UUID.fromString(value.substring(separator + 1).trim())
            );
        }

        public String selector() {
            return kind.name() + ":" + runId;
        }
    }

    record RateCardResolution(
        UUID rateCardVersionId,
        String provider,
        String model,
        String currency,
        BigDecimal inputTokenRate,
        BigDecimal outputTokenRate,
        boolean modelCallRequired
    ) {
        public RateCardResolution {
            provider = Objects.requireNonNull(provider, "provider");
            model = Objects.requireNonNull(model, "model");
            currency = Objects.requireNonNull(currency, "currency");
            inputTokenRate = Objects.requireNonNull(
                inputTokenRate, "inputTokenRate"
            );
            outputTokenRate = Objects.requireNonNull(
                outputTokenRate, "outputTokenRate"
            );
            if (provider.isBlank() || model.isBlank()
                || !currency.matches("[A-Z]{3}")
                || inputTokenRate.signum() < 0
                || outputTokenRate.signum() < 0) {
                throw new IllegalArgumentException("rate-card values are invalid");
            }
            if (modelCallRequired && rateCardVersionId == null) {
                throw new IllegalArgumentException(
                    "model-backed cost estimate requires a rate-card version"
                );
            }
        }
    }

    enum CostEstimateStatus {
        ESTIMATED,
        NOT_CONFIGURED
    }

    record EvidenceResolution(
        UUID datasetId,
        UUID revisionId,
        String purpose,
        int itemCount,
        String contentHash,
        boolean allAdjudicated,
        UUID annotationBatchId,
        String annotationBatchStatus,
        String selectedSampleHash,
        String samplingDesignDigest,
        Integer targetSize,
        Integer adjudicatedSize,
        Integer remainingLabels,
        Double effectiveSampleSize,
        UUID pilotSnapshotId,
        String pilotStatus,
        String batchPilotHash,
        String pilotSnapshotHash,
        String contaminationStatus
    ) {
    }

    record ResolvedEvidence(
        EvidenceRevisionRef revision,
        String labelStatus,
        int labeledCount,
        int targetCount,
        int remainingCount,
        Double effectiveSampleSize
    ) {
    }

    record ResolvedPreflight(
        UUID preflightId,
        UUID projectId,
        String evaluatorCode,
        String actorId,
        UUID profilePublicationId,
        PreflightRequest request,
        long baselineHeadRevision,
        EvaluatorVersionRef baseline,
        EvaluatorVersionRef candidate,
        PolicyResolution policy,
        List<ResolvedEvidence> evidence,
        boolean eligible,
        int estimatedRuns,
        long estimatedTokens,
        Double estimatedCost,
        RateCardResolution rateCard,
        CostEstimateStatus estimateStatus,
        CostAttributionStatus costStatus,
        List<String> reasonCodes,
        String requestHash,
        String resolvedHash,
        Instant createdAt,
        Instant expiresAt
    ) {
        public ResolvedPreflight {
            evidence = evidence == null ? List.of() : List.copyOf(evidence);
            reasonCodes = reasonCodes == null ? List.of() : List.copyOf(reasonCodes);
            if (estimateStatus == CostEstimateStatus.ESTIMATED
                && (rateCard == null || estimatedCost == null)) {
                throw new IllegalArgumentException(
                    "estimated preflight cost requires a rate-card snapshot"
                );
            }
            if (costStatus != CostAttributionStatus.UNAVAILABLE) {
                throw new IllegalArgumentException(
                    "actual cost attribution is unavailable before execution"
                );
            }
        }
    }

    record CreateComparison(
        UUID comparisonId,
        ResolvedPreflight preflight,
        String idempotencyKeyHash,
        String requestHash,
        UUID correlationId,
        Instant now
    ) {
    }

    record StoredComparison(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        ComparisonType type,
        ComparisonPurpose purpose,
        ComparisonStatus status,
        EvaluatorVersionRef baseline,
        EvaluatorVersionRef candidate,
        UUID policyVersionId,
        String requestFingerprint,
        String contentHash,
        String metricSnapshotHash,
        String recommendation,
        JsonNode recommendationReasons,
        long baselineHeadRevisionAtCreation,
        long aggregateRevision,
        String failureCode,
        String createdBy,
        Instant createdAt,
        Instant updatedAt,
        Instant readyAt
    ) {
    }

    Mono<EvaluatorVersionRef> findVersion(
        String evaluatorCode,
        UUID versionId
    );

    Mono<UUID> findProfilePublication(UUID projectId);

    Mono<EvaluatorVersionRef> findBaseline(
        UUID projectId,
        String evaluatorCode,
        BaselineMode mode,
        ManualRunIdentity manualRun
    );

    Mono<RateCardResolution> findRateCard(
        UUID projectId,
        UUID profilePublicationId,
        String evaluatorCode,
        UUID evaluatorVersionId,
        Instant effectiveAt
    );

    Mono<PolicyResolution> findPolicy(
        UUID projectId,
        String evaluatorCode,
        UUID policyVersionId
    );

    Mono<EvidenceResolution> findEvidence(
        UUID projectId,
        UUID revisionId
    );

    Mono<Long> baselineHeadRevision(UUID projectId, String evaluatorCode);

    Mono<ResolvedPreflight> savePreflight(ResolvedPreflight preflight);

    Mono<ResolvedPreflight> findPreflight(
        UUID projectId,
        String evaluatorCode,
        UUID preflightId,
        String actorId,
        Instant now
    );

    Mono<StoredComparison> create(CreateComparison command);
}
