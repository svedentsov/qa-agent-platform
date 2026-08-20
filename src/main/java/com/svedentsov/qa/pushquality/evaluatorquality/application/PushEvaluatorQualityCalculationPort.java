package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricEstimateV2;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.Recommendation;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Immutable read/atomic-write boundary for comparison calculation. */
public interface PushEvaluatorQualityCalculationPort {

    record CalculationHeader(
        UUID comparisonId,
        UUID projectId,
        String evaluatorCode,
        ComparisonPurpose purpose,
        ComparisonType comparisonType,
        UUID baselineVersionId,
        String baselineArtifactDigest,
        UUID candidateVersionId,
        String candidateArtifactDigest,
        UUID policyVersionId,
        long policyVersion,
        String policyContentHash,
        JsonNode policy,
        long aggregateRevision,
        String requestFingerprint
    ) {
    }

    record EvidenceInput(
        EvidenceSource source,
        UUID datasetId,
        UUID datasetRevisionId,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest,
        String labelStatus,
        int labeledCount,
        int targetCount,
        int remainingCount,
        Double effectiveSampleSize
    ) {
    }

    record ObservationInput(
        EvidenceSource source,
        ComparisonSide side,
        UUID observationId,
        UUID testRunId,
        UUID evaluatorVersionId,
        String artifactDigest,
        UUID datasetId,
        UUID datasetRevisionId,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest,
        String evidenceDigest,
        String technicalStatus,
        int eligibleRows,
        int evaluatedRows,
        int decidedRows,
        int missingRows,
        int errorRows,
        int abstainedRows,
        String projectorVersion,
        String calculatorVersion,
        String statisticalMethodVersion,
        String rngAlgorithmVersion,
        CostAttributionStatus costAttributionStatus,
        Map<MetricCode, MetricEstimateV2> metrics
    ) {
        public ObservationInput {
            metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
        }
    }

    record PairedEvidenceItem(
        EvidenceSource source,
        UUID datasetRevisionId,
        UUID revisionItemId,
        JsonNode oracleSnapshot,
        String baselineStatus,
        JsonNode baselinePrediction,
        String baselineErrorCode,
        String candidateStatus,
        JsonNode candidatePrediction,
        String candidateErrorCode,
        String stratum,
        String samplingUnitId,
        String clusterId,
        Integer samplingStage,
        Double inclusionProbability
    ) {
    }

    record SliceProjection(
        UUID id,
        EvidenceSource source,
        UUID datasetId,
        UUID datasetRevisionId,
        UUID baselineObservationId,
        UUID candidateObservationId,
        UUID baselineTestRunId,
        UUID candidateTestRunId,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest,
        String sliceDefinitionDigest
    ) {
    }

    record ItemProjection(
        UUID id,
        UUID sliceId,
        EvidenceSource source,
        UUID datasetRevisionId,
        UUID revisionItemId,
        String evidenceItemDigest,
        Boolean baselineCorrect,
        boolean candidateCorrect,
        String oracleOutcome,
        String baselineOutcome,
        String candidateOutcome,
        String classificationCode,
        String transitionCode,
        JsonNode evidenceRefs,
        double sampleWeight
    ) {
    }

    record CalculatedComparison(
        CalculationHeader header,
        List<SliceProjection> slices,
        List<ItemProjection> items,
        Recommendation recommendation,
        String metricSnapshotHash,
        String contentHash,
        JsonNode recommendationSnapshot
    ) {
        public CalculatedComparison {
            slices = slices == null ? List.of() : List.copyOf(slices);
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    Mono<CalculationHeader> findNextReady(
        String projectorVersion,
        String calculatorVersion
    );

    Flux<EvidenceInput> loadEvidence(UUID comparisonId);

    Flux<ObservationInput> loadObservations(
        UUID comparisonId,
        String projectorVersion,
        String calculatorVersion
    );

    Flux<PairedEvidenceItem> loadItems(
        UUID comparisonId,
        ComparisonType comparisonType,
        String projectorVersion,
        String calculatorVersion
    );

    /** Returns false when another calculator already won the revision race. */
    Mono<Boolean> store(CalculatedComparison value, Instant now);

    Mono<Boolean> fail(
        UUID comparisonId,
        long expectedAggregateRevision,
        String failureCode,
        Instant now
    );
}
