package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.OracleAuthorityModel;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Bulk, project-scoped projection boundary for evaluator quality reads. */
public interface PushEvaluatorQualityReadPort {

    record VersionView(
        UUID versionId,
        int version,
        String artifactDigest,
        String label
    ) {
    }

    record CatalogEntry(
        String evaluatorCode,
        String evaluatorName,
        String familyCode,
        VersionView currentVersion
    ) {
    }

    record BaselineHead(
        VersionView approvedVersion,
        VersionView goldenVersion,
        long aggregateRevision,
        long monotonicSequence,
        Instant updatedAt
    ) {
    }

    record PolicyView(
        UUID policyVersionId,
        long version,
        String label,
        boolean published
    ) {
    }

    record DecisionView(
        UUID eventId,
        String verdict,
        String rationale,
        String actor,
        Instant decidedAt
    ) {
    }

    record ComparisonView(
        UUID comparisonId,
        UUID projectId,
        String evaluatorCode,
        String evaluatorName,
        ComparisonType type,
        ComparisonPurpose purpose,
        ComparisonStatus status,
        VersionView baseline,
        VersionView candidate,
        UUID policyVersionId,
        long policyVersion,
        String recommendation,
        List<String> recommendationReasons,
        JsonNode recommendationSnapshot,
        String contentHash,
        String metricSnapshotHash,
        long aggregateRevision,
        String failureCode,
        String createdBy,
        Instant createdAt,
        Instant updatedAt,
        Instant readyAt,
        DecisionView latestDecision
    ) {
        public ComparisonView {
            recommendationReasons = recommendationReasons == null
                ? List.of() : List.copyOf(recommendationReasons);
        }
    }

    record EvidenceView(
        UUID comparisonId,
        EvidenceSource source,
        OracleAuthorityModel oracleAuthorityModel,
        UUID datasetId,
        UUID revisionId,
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

    record LatestMarker(
        String evaluatorCode,
        UUID comparisonId,
        String recommendation,
        String humanVerdict,
        ComparisonStatus status,
        long aggregateRevision,
        Instant updatedAt,
        Double fleetRawPValue
    ) {
    }

    record ItemView(
        UUID itemId,
        EvidenceSource source,
        UUID sourceRunId,
        UUID sourceRowId,
        UUID rowEvaluationId,
        UUID revisionItemId,
        int ordinal,
        String oracleOutcome,
        String baselineOutcome,
        String candidateOutcome,
        String classificationCode,
        String transitionCode,
        boolean candidateCorrect,
        Boolean baselineCorrect,
        JsonNode inputSnapshot,
        JsonNode oracleSnapshot,
        JsonNode baselinePrediction,
        JsonNode candidatePrediction,
        String baselineStatus,
        String candidateStatus,
        String baselineErrorCode,
        String candidateErrorCode,
        double sampleWeight
    ) {
    }

    record ComparisonOutcomeView(
        int totalCount,
        int matchedCount,
        int excludedCount,
        int regressedCount,
        int improvedCount,
        int unchangedCount,
        int missingCount,
        int errorCount,
        Double attributedCost,
        String currency
    ) {
    }

    Flux<CatalogEntry> listCatalog();

    Mono<CatalogEntry> findCatalog(String evaluatorCode);

    Flux<VersionView> listVersions(String evaluatorCode, int limit);

    Mono<BaselineHead> findBaselineHead(
        UUID projectId,
        String evaluatorCode
    );

    Flux<PolicyView> listPolicies(
        UUID projectId,
        String evaluatorCode
    );

    Flux<LatestMarker> listLatestMarkers(UUID projectId, Instant asOf);

    Flux<ComparisonView> listComparisons(
        UUID projectId,
        String evaluatorCode,
        int offset,
        int limit
    );

    Mono<Long> countComparisons(UUID projectId, String evaluatorCode);

    Mono<ComparisonView> findComparison(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    );

    Mono<ComparisonOutcomeView> comparisonOutcome(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    );

    Flux<EvidenceView> listEvidence(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId
    );

    /** One bounded query for evaluator timeline source revisions. */
    Flux<EvidenceView> listEvidenceForEvaluator(
        UUID projectId,
        String evaluatorCode
    );

    Flux<ItemView> listItems(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String filterCode,
        int offset,
        int limit
    );

    Mono<Long> countItems(
        UUID projectId,
        String evaluatorCode,
        UUID comparisonId,
        String filterCode
    );
}
