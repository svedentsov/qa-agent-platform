package com.svedentsov.qa.pushquality.evaluatorquality.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Versioned, undefined-safe contracts for evaluator quality evidence.
 *
 * <p>The existing dataset quality V1 doubles intentionally remain untouched.
 * These contracts are an independent approval-grade boundary: absent evidence
 * is represented by an explicit status and can never silently become zero.</p>
 */
public final class PushEvaluatorQualityContracts {

    private PushEvaluatorQualityContracts() {
    }

    public enum EvidenceSource { GOLDEN, PRODUCTION }

    public enum OracleAuthorityModel {
        HUMAN_INDEPENDENT,
        AI_OPERATED,
        UNKNOWN
    }

    public enum TaskType { BINARY, MULTICLASS, SCORE, HYBRID }

    public enum RiskMode { BALANCED, FN_SENSITIVE, FP_SENSITIVE }

    public enum MetricDirection { HIGHER_IS_BETTER, LOWER_IS_BETTER }

    public enum MetricStatus {
        DEFINED,
        UNDEFINED,
        UNAVAILABLE,
        INSUFFICIENT_EVIDENCE
    }

    public enum MetricCode {
        TRUE_POSITIVES,
        FALSE_POSITIVES,
        TRUE_NEGATIVES,
        FALSE_NEGATIVES,
        ABSTAINED,
        ACCURACY,
        PRECISION,
        RECALL,
        SPECIFICITY,
        F1,
        F_BETA,
        FALSE_POSITIVE_RATE,
        FALSE_NEGATIVE_RATE,
        FALSE_DISCOVERY_RATE,
        AGREEMENT,
        MANUAL_AGREEMENT,
        KRIPPENDORFF_ALPHA,
        COVERAGE,
        DECISION_COVERAGE,
        ABSTAIN_RATE,
        ERROR_RATE,
        MISSING_RATE,
        LATENCY_P50_MS,
        LATENCY_P95_MS,
        LATENCY_P99_MS,
        LATENCY_TOTAL_MS,
        INPUT_TOKENS,
        OUTPUT_TOKENS,
        CACHED_TOKENS,
        REASONING_TOKENS,
        TOTAL_TOKENS,
        COST
    }

    public enum ComparisonPurpose { APPROVAL, EXPLORATORY }

    public enum ComparisonType { PAIR, INITIAL_BASELINE }

    public enum BaselineMode {
        PREVIOUS_APPROVED,
        GOLDEN_VERSION,
        MANUAL_RUN,
        SAVED_VERSION,
        NONE
    }

    public enum ComparisonStatus {
        REQUESTED,
        VALIDATING,
        RUN_SLOTS_RESERVED,
        EVIDENCE_RUNS_QUEUED,
        EVIDENCE_RUNNING,
        OBSERVATIONS_PROJECTING,
        CALCULATING,
        READY,
        FAILED,
        CANCELLED,
        STALE
    }

    public enum ComparisonSide { BASELINE, CANDIDATE }

    public enum RunSlotStatus {
        RESERVED,
        QUEUED,
        RUNNING,
        COMPLETED,
        FAILED,
        CANCELLED
    }

    public enum RecommendationStatus {
        INCOMPARABLE,
        LABEL_QUALITY_BLOCKED,
        TECHNICAL_BLOCKED,
        INSUFFICIENT_EVIDENCE,
        QUALITY_BELOW_FLOOR,
        REGRESSION_LIKELY,
        INITIAL_BASELINE_READY,
        IMPROVEMENT_LIKELY,
        NO_MATERIAL_CHANGE,
        INCONCLUSIVE_OR_MIXED
    }

    public enum HumanVerdict {
        PENDING,
        APPROVED,
        REJECTED,
        NEEDS_MORE_DATA,
        REVOKED
    }

    public enum DecisionSubtype { STANDARD, INITIAL_BASELINE, OVERRIDE, REVOKE }

    public enum BaselineKind { PREVIOUS_APPROVED, GOLDEN }

    public enum BaselineEventType { PROMOTED, PINNED, UNPINNED, REVOKED }

    public enum CostAttributionStatus {
        EXACT,
        ALLOCATED,
        PARTIAL,
        NOT_CONFIGURED,
        UNAVAILABLE
    }

    public enum AnnotationRole { REVIEWER_A, REVIEWER_B, ADJUDICATOR }

    public enum AnnotationBatchStatus {
        DRAFT,
        FRAME_FROZEN,
        SCREENING,
        SAMPLING,
        LABELING,
        ADJUDICATING,
        READY_TO_PUBLISH,
        PUBLISHED,
        CANCELLED
    }

    public enum AnnotationPilotStatus {
        REQUESTED,
        RUN_SLOTS_RESERVED,
        RUNNING,
        AGGREGATING,
        READY,
        FAILED,
        CANCELLED
    }

    public enum AssignmentStatus { AVAILABLE, CLAIMED, SUBMITTED, EXPIRED }

    public enum PolicyStatus { DRAFT, PUBLISHED, RETIRED }

    public enum ObservationStatus { PROJECTING, READY, FAILED, LINEAGE_INCOMPLETE }

    public enum EvidenceItemKind { FULL_ORACLE_EVIDENCE, REDACTED_OPERATIONAL_EVIDENCE }

    public record ConfidenceInterval(
        Double lower,
        Double upper,
        String method
    ) {
        public ConfidenceInterval {
            method = requireText(method, "method");
            if ((lower == null) != (upper == null)) {
                throw new IllegalArgumentException(
                    "confidence interval bounds must both be present or absent"
                );
            }
            if (lower != null && (!Double.isFinite(lower)
                || !Double.isFinite(upper) || lower > upper)) {
                throw new IllegalArgumentException("invalid confidence interval");
            }
        }

        public static ConfidenceInterval unavailable(String method) {
            return new ConfidenceInterval(null, null, method);
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MetricEstimateV2(
        MetricCode metric,
        MetricDirection direction,
        MetricStatus status,
        Double value,
        Double numerator,
        Double denominator,
        int sampleSize,
        Double effectiveSampleSize,
        double confidenceLevel,
        ConfidenceInterval confidenceInterval,
        boolean weighted,
        String weightMethod,
        String varianceMethod,
        String samplingDesignDigest,
        String reasonCode
    ) {
        public MetricEstimateV2 {
            Objects.requireNonNull(metric, "metric");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(confidenceInterval, "confidenceInterval");
            if (sampleSize < 0) {
                throw new IllegalArgumentException("sampleSize must be non-negative");
            }
            if (!(confidenceLevel > 0.0 && confidenceLevel < 1.0)) {
                throw new IllegalArgumentException("confidenceLevel must be between 0 and 1");
            }
            requireFinite(value, "value");
            requireFinite(numerator, "numerator");
            requireFinite(denominator, "denominator");
            requireFinite(effectiveSampleSize, "effectiveSampleSize");
            if (denominator != null && denominator < 0.0) {
                throw new IllegalArgumentException("denominator must be non-negative");
            }
            if (effectiveSampleSize != null && effectiveSampleSize < 0.0) {
                throw new IllegalArgumentException("effectiveSampleSize must be non-negative");
            }
            if (status == MetricStatus.DEFINED) {
                if (value == null) {
                    throw new IllegalArgumentException("DEFINED metric requires value");
                }
                if (denominator != null && denominator == 0.0) {
                    throw new IllegalArgumentException("zero denominator cannot be DEFINED");
                }
            } else if (value != null) {
                throw new IllegalArgumentException(
                    status + " metric cannot carry a numeric value"
                );
            }
            if (status == MetricStatus.UNDEFINED
                && (reasonCode == null || reasonCode.isBlank())) {
                reasonCode = "ZERO_DENOMINATOR";
            }
            if (status != MetricStatus.DEFINED
                && (reasonCode == null || reasonCode.isBlank())) {
                throw new IllegalArgumentException(
                    "non-defined metric requires reasonCode"
                );
            }
            if (!weighted && (weightMethod != null || samplingDesignDigest != null)) {
                throw new IllegalArgumentException(
                    "unweighted metric cannot carry weight metadata"
                );
            }
        }

        public static MetricEstimateV2 defined(
            MetricCode metric,
            MetricDirection direction,
            double value,
            double numerator,
            double denominator,
            int sampleSize,
            double confidenceLevel,
            ConfidenceInterval interval
        ) {
            return new MetricEstimateV2(
                metric, direction, MetricStatus.DEFINED, value, numerator,
                denominator, sampleSize, null, confidenceLevel, interval,
                false, null, interval.method(), null, null
            );
        }

        public static MetricEstimateV2 undefined(
            MetricCode metric,
            MetricDirection direction,
            double numerator,
            double denominator,
            int sampleSize,
            double confidenceLevel,
            String reasonCode
        ) {
            return unavailable(
                metric, direction, MetricStatus.UNDEFINED, numerator,
                denominator, sampleSize, confidenceLevel, reasonCode
            );
        }

        public static MetricEstimateV2 unavailable(
            MetricCode metric,
            MetricDirection direction,
            MetricStatus status,
            Double numerator,
            Double denominator,
            int sampleSize,
            double confidenceLevel,
            String reasonCode
        ) {
            if (status == MetricStatus.DEFINED) {
                throw new IllegalArgumentException("use defined factory for DEFINED metrics");
            }
            return new MetricEstimateV2(
                metric, direction, status, null, numerator, denominator,
                sampleSize, null, confidenceLevel,
                ConfidenceInterval.unavailable("NOT_COMPUTED"), false,
                null, null, null, reasonCode
            );
        }
    }

    public record MetricThreshold(
        MetricCode metric,
        double absoluteFloor,
        double regressionMargin,
        double improvementMargin,
        double equivalenceHalfWidth,
        double maximumCiHalfWidth,
        int minimumPositiveDenominator,
        int minimumNegativeDenominator
    ) {
        public MetricThreshold {
            Objects.requireNonNull(metric, "metric");
            if (regressionMargin < 0 || improvementMargin < 0
                || equivalenceHalfWidth <= 0 || maximumCiHalfWidth <= 0
                || minimumPositiveDenominator < 0
                || minimumNegativeDenominator < 0) {
                throw new IllegalArgumentException("invalid metric threshold");
            }
        }
    }

    public record TechnicalPolicy(
        double coverageFloor,
        double decisionCoverageFloor,
        double abstainRateCeiling,
        double allowedCoverageDrop,
        double allowedDecisionCoverageDrop,
        double allowedAbstainRateIncrease,
        int unexpectedMissingCeiling,
        int unexpectedErrorCeiling,
        Map<MetricCode, Double> hardSlos,
        boolean costGateRequired
    ) {
        public TechnicalPolicy {
            requireRate(coverageFloor, "coverageFloor");
            requireRate(decisionCoverageFloor, "decisionCoverageFloor");
            requireRate(abstainRateCeiling, "abstainRateCeiling");
            requireRate(allowedCoverageDrop, "allowedCoverageDrop");
            requireRate(allowedDecisionCoverageDrop, "allowedDecisionCoverageDrop");
            requireRate(allowedAbstainRateIncrease, "allowedAbstainRateIncrease");
            if (unexpectedMissingCeiling < 0 || unexpectedErrorCeiling < 0) {
                throw new IllegalArgumentException("technical ceilings must be non-negative");
            }
            hardSlos = hardSlos == null ? Map.of() : Map.copyOf(hardSlos);
            if (hardSlos.entrySet().stream().anyMatch(entry ->
                entry.getKey() == null || entry.getValue() == null
                    || !Double.isFinite(entry.getValue())
                    || entry.getValue() < 0.0
            )) {
                throw new IllegalArgumentException(
                    "technical hard SLOs must be finite and non-negative"
                );
            }
        }
    }

    public record StatisticalPolicy(
        double alpha,
        double confidenceLevel,
        double power,
        int bootstrapReplications,
        long deterministicSeed,
        double agreementAlphaLowerBound,
        double agreementMaximumCiHalfWidth,
        Map<MetricCode, Double> minimumDetectableDeltas
    ) {
        public StatisticalPolicy {
            if (!(alpha > 0 && alpha < 1)
                || !(confidenceLevel > 0 && confidenceLevel < 1)
                || !(power > 0 && power < 1)
                || bootstrapReplications < 100
                || agreementMaximumCiHalfWidth <= 0) {
                throw new IllegalArgumentException("invalid statistical policy");
            }
            minimumDetectableDeltas = minimumDetectableDeltas == null
                ? Map.of() : Map.copyOf(minimumDetectableDeltas);
        }
    }

    public record QualityPolicyVersion(
        UUID id,
        UUID projectId,
        String evaluatorCode,
        long version,
        TaskType taskType,
        RiskMode riskMode,
        MetricCode primaryMetric,
        List<MetricCode> guardMetrics,
        Set<EvidenceSource> requiredSources,
        Map<String, String> outcomeMapping,
        Map<MetricCode, MetricThreshold> thresholds,
        TechnicalPolicy technicalPolicy,
        StatisticalPolicy statisticalPolicy,
        PolicyStatus status,
        String contentHash,
        String authorId,
        Instant createdAt
    ) {
        public QualityPolicyVersion {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = requireEvaluatorCode(evaluatorCode);
            if (version <= 0) {
                throw new IllegalArgumentException("policy version must be positive");
            }
            Objects.requireNonNull(taskType, "taskType");
            Objects.requireNonNull(riskMode, "riskMode");
            Objects.requireNonNull(primaryMetric, "primaryMetric");
            guardMetrics = guardMetrics == null ? List.of() : List.copyOf(guardMetrics);
            requiredSources = requiredSources == null ? Set.of() : Set.copyOf(requiredSources);
            outcomeMapping = outcomeMapping == null ? Map.of() : Map.copyOf(outcomeMapping);
            thresholds = thresholds == null ? Map.of() : Map.copyOf(thresholds);
            Objects.requireNonNull(technicalPolicy, "technicalPolicy");
            Objects.requireNonNull(statisticalPolicy, "statisticalPolicy");
            Objects.requireNonNull(status, "status");
            contentHash = requireSha256(contentHash, "contentHash");
            authorId = requireText(authorId, "authorId");
            Objects.requireNonNull(createdAt, "createdAt");
            if (status == PolicyStatus.PUBLISHED) {
                if (taskType != TaskType.BINARY) {
                    throw new IllegalArgumentException(
                        "POLICY_TASK_TYPE_NOT_IMPLEMENTED_FAIL_CLOSED"
                    );
                }
                if (!requiredSources.containsAll(Set.of(
                    EvidenceSource.GOLDEN,
                    EvidenceSource.PRODUCTION
                ))) {
                    throw new IllegalArgumentException(
                        "published approval policy requires both evidence sources"
                    );
                }
                Set<MetricCode> mandatoryMetrics = new java.util.LinkedHashSet<>();
                mandatoryMetrics.add(primaryMetric);
                mandatoryMetrics.addAll(guardMetrics);
                if (!thresholds.keySet().containsAll(mandatoryMetrics)
                    || !statisticalPolicy.minimumDetectableDeltas().keySet()
                        .containsAll(mandatoryMetrics)) {
                    throw new IllegalArgumentException(
                        "published policy requires margins and MDE for every "
                            + "primary and guard metric"
                    );
                }
                if (taskType == TaskType.BINARY) {
                    validateBinaryOutcomeMapping(outcomeMapping);
                }
                Set<MetricCode> hardSlos = technicalPolicy.hardSlos().keySet();
                boolean latencyConfigured = hardSlos.stream().anyMatch(metric ->
                    metric == MetricCode.LATENCY_P50_MS
                        || metric == MetricCode.LATENCY_P95_MS
                        || metric == MetricCode.LATENCY_P99_MS
                        || metric == MetricCode.LATENCY_TOTAL_MS
                );
                boolean tokensConfigured = hardSlos.stream().anyMatch(metric ->
                    metric == MetricCode.INPUT_TOKENS
                        || metric == MetricCode.OUTPUT_TOKENS
                        || metric == MetricCode.CACHED_TOKENS
                        || metric == MetricCode.REASONING_TOKENS
                        || metric == MetricCode.TOTAL_TOKENS
                );
                if (!latencyConfigured || !tokensConfigured
                    || !hardSlos.contains(MetricCode.COST)
                    || !technicalPolicy.costGateRequired()) {
                    throw new IllegalArgumentException(
                        "PUBLISHED_POLICY_REQUIRES_LATENCY_TOKEN_COST_SLOS"
                    );
                }
            }
        }

        private static void validateBinaryOutcomeMapping(
            Map<String, String> mapping
        ) {
            Map<String, String> normalized = mapping.entrySet().stream()
                .collect(java.util.stream.Collectors.toUnmodifiableMap(
                    entry -> entry.getKey().trim().toUpperCase(Locale.ROOT),
                    entry -> entry.getValue().trim().toUpperCase(Locale.ROOT)
                ));
            Set<String> required = Set.of(
                "PASS", "WARN", "REVIEW", "BLOCK", "ABSTAIN"
            );
            if (!normalized.keySet().containsAll(required)
                || normalized.values().stream().anyMatch(value -> !Set.of(
                    "POSITIVE", "NEGATIVE", "ABSTAINED"
                ).contains(value))
                || !"ABSTAINED".equals(normalized.get("ABSTAIN"))
                || !normalized.containsValue("POSITIVE")
                || !normalized.containsValue("NEGATIVE")) {
                throw new IllegalArgumentException(
                    "published binary policy requires a complete explicit "
                        + "PASS/WARN/REVIEW/BLOCK/ABSTAIN outcome mapping"
                );
            }
        }
    }

    public record EvaluatorVersionRef(
        UUID versionId,
        int versionNumber,
        String artifactDigest,
        String authorId
    ) {
        public EvaluatorVersionRef {
            Objects.requireNonNull(versionId, "versionId");
            if (versionNumber <= 0) {
                throw new IllegalArgumentException("versionNumber must be positive");
            }
            artifactDigest = requireSha256(artifactDigest, "artifactDigest");
            authorId = requireText(authorId, "authorId");
        }
    }

    public record EvidenceRevisionRef(
        EvidenceSource source,
        OracleAuthorityModel oracleAuthorityModel,
        UUID datasetId,
        UUID datasetRevisionId,
        String populationFingerprint,
        String manifestDigest,
        String samplingDesignDigest
    ) {
        public EvidenceRevisionRef {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(oracleAuthorityModel, "oracleAuthorityModel");
            Objects.requireNonNull(datasetId, "datasetId");
            Objects.requireNonNull(datasetRevisionId, "datasetRevisionId");
            populationFingerprint = requireSha256(
                populationFingerprint, "populationFingerprint"
            );
            manifestDigest = requireSha256(manifestDigest, "manifestDigest");
            if (source == EvidenceSource.PRODUCTION) {
                samplingDesignDigest = requireSha256(
                    samplingDesignDigest, "samplingDesignDigest"
                );
            }
        }
    }

    public record ComparisonIdentity(
        UUID comparisonId,
        UUID projectId,
        String evaluatorCode,
        ComparisonPurpose purpose,
        ComparisonType type,
        EvaluatorVersionRef baseline,
        EvaluatorVersionRef candidate,
        UUID policyVersionId,
        String requestFingerprint,
        String contentHash,
        ComparisonStatus status,
        long aggregateRevision,
        Instant createdAt
    ) {
        public ComparisonIdentity {
            Objects.requireNonNull(comparisonId, "comparisonId");
            Objects.requireNonNull(projectId, "projectId");
            evaluatorCode = requireEvaluatorCode(evaluatorCode);
            Objects.requireNonNull(purpose, "purpose");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(candidate, "candidate");
            Objects.requireNonNull(policyVersionId, "policyVersionId");
            requestFingerprint = requireSha256(
                requestFingerprint, "requestFingerprint"
            );
            if (contentHash != null) {
                contentHash = requireSha256(contentHash, "contentHash");
            }
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(createdAt, "createdAt");
            if (aggregateRevision <= 0) {
                throw new IllegalArgumentException("aggregateRevision must be positive");
            }
            if (type == ComparisonType.PAIR && baseline == null) {
                throw new IllegalArgumentException("PAIR requires baseline");
            }
            if (type == ComparisonType.INITIAL_BASELINE && baseline != null) {
                throw new IllegalArgumentException(
                    "INITIAL_BASELINE cannot contain baseline"
                );
            }
        }
    }

    public record TechnicalObservation(
        EvidenceSource source,
        int eligibleRows,
        int evaluatedRows,
        int decidedRows,
        int missingRows,
        int errorRows,
        int abstainedRows,
        double coverage,
        double decisionCoverage,
        double abstainRate,
        CostAttributionStatus costAttributionStatus,
        Map<MetricCode, MetricEstimateV2> metrics
    ) {
        public TechnicalObservation {
            Objects.requireNonNull(source, "source");
            if (eligibleRows < 0 || evaluatedRows < 0 || decidedRows < 0
                || missingRows < 0 || errorRows < 0 || abstainedRows < 0
                || evaluatedRows > eligibleRows || decidedRows > eligibleRows) {
                throw new IllegalArgumentException("invalid technical counts");
            }
            requireRate(coverage, "coverage");
            requireRate(decisionCoverage, "decisionCoverage");
            requireRate(abstainRate, "abstainRate");
            Objects.requireNonNull(costAttributionStatus, "costAttributionStatus");
            metrics = metrics == null ? Map.of() : Map.copyOf(metrics);
        }
    }

    public record TechnicalGateFinding(
        String reasonCode,
        EvidenceSource source,
        MetricCode metric,
        boolean blocking,
        Double baselineValue,
        Double candidateValue,
        Double threshold
    ) {
        public TechnicalGateFinding {
            reasonCode = requireText(reasonCode, "reasonCode");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(metric, "metric");
        }
    }

    public record SourceEffect(
        EvidenceSource source,
        String sliceCode,
        MetricCode metric,
        MetricStatus status,
        MetricDirection direction,
        Double baseline,
        Double candidate,
        ConfidenceInterval candidateInterval,
        Double delta,
        ConfidenceInterval deltaInterval,
        double absoluteFloor,
        double regressionMargin,
        double improvementMargin,
        double equivalenceHalfWidth,
        boolean primary,
        boolean mandatory
    ) {
        public SourceEffect {
            Objects.requireNonNull(source, "source");
            sliceCode = sliceCode == null || sliceCode.isBlank()
                ? "ALL" : sliceCode.trim();
            Objects.requireNonNull(metric, "metric");
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(direction, "direction");
            Objects.requireNonNull(candidateInterval, "candidateInterval");
            Objects.requireNonNull(deltaInterval, "deltaInterval");
        }

        public SourceEffect(
            EvidenceSource source,
            MetricCode metric,
            MetricStatus status,
            MetricDirection direction,
            Double baseline,
            Double candidate,
            ConfidenceInterval candidateInterval,
            Double delta,
            ConfidenceInterval deltaInterval,
            double absoluteFloor,
            double regressionMargin,
            double improvementMargin,
            double equivalenceHalfWidth,
            boolean primary,
            boolean mandatory
        ) {
            this(
                source, "ALL", metric, status, direction, baseline, candidate,
                candidateInterval, delta, deltaInterval, absoluteFloor,
                regressionMargin, improvementMargin, equivalenceHalfWidth,
                primary, mandatory
            );
        }
    }

    public record Recommendation(
        RecommendationStatus status,
        UUID policyVersionId,
        List<String> reasonCodes,
        List<TechnicalGateFinding> technicalFindings,
        List<SourceEffect> effects,
        int remainingLabels,
        String contentHash
    ) {
        public Recommendation {
            Objects.requireNonNull(status, "status");
            Objects.requireNonNull(policyVersionId, "policyVersionId");
            reasonCodes = reasonCodes == null ? List.of() : List.copyOf(reasonCodes);
            technicalFindings = technicalFindings == null
                ? List.of() : List.copyOf(technicalFindings);
            effects = effects == null ? List.of() : List.copyOf(effects);
            if (remainingLabels < 0) {
                throw new IllegalArgumentException("remainingLabels must be non-negative");
            }
            contentHash = requireSha256(contentHash, "contentHash");
        }

        public boolean hardBlocked() {
            return switch (status) {
                case INCOMPARABLE, LABEL_QUALITY_BLOCKED,
                    TECHNICAL_BLOCKED, INSUFFICIENT_EVIDENCE -> true;
                default -> false;
            };
        }
    }

    public record HumanDecision(
        UUID eventId,
        UUID comparisonId,
        HumanVerdict verdict,
        DecisionSubtype subtype,
        String actorId,
        String rationale,
        RecommendationStatus recommendationSnapshot,
        String comparisonContentHash,
        long aggregateRevision,
        Instant decidedAt
    ) {
        public HumanDecision {
            Objects.requireNonNull(eventId, "eventId");
            Objects.requireNonNull(comparisonId, "comparisonId");
            Objects.requireNonNull(verdict, "verdict");
            Objects.requireNonNull(subtype, "subtype");
            actorId = requireText(actorId, "actorId");
            Objects.requireNonNull(recommendationSnapshot, "recommendationSnapshot");
            comparisonContentHash = requireSha256(
                comparisonContentHash, "comparisonContentHash"
            );
            if (aggregateRevision <= 0) {
                throw new IllegalArgumentException("aggregateRevision must be positive");
            }
            Objects.requireNonNull(decidedAt, "decidedAt");
            if ((verdict == HumanVerdict.REJECTED
                || verdict == HumanVerdict.NEEDS_MORE_DATA
                || subtype == DecisionSubtype.OVERRIDE
                || subtype == DecisionSubtype.REVOKE)
                && (rationale == null || rationale.isBlank())) {
                throw new IllegalArgumentException(
                    "this decision requires a rationale"
                );
            }
        }
    }

    public record Capabilities(
        boolean canViewOracleRows,
        boolean canCreateComparison,
        boolean canCancelOrRetry,
        boolean canDecide,
        boolean canOverride,
        boolean canPinBaseline,
        boolean canAnnotate,
        boolean canAdjudicate,
        boolean canUseEarlyFixtures,
        Map<String, String> reasonCodes
    ) {
        public Capabilities {
            reasonCodes = reasonCodes == null ? Map.of() : Map.copyOf(reasonCodes);
        }
    }

    public record RateCardSnapshot(
        UUID rateCardVersionId,
        String provider,
        String model,
        String currency,
        BigDecimal inputTokenRate,
        BigDecimal outputTokenRate,
        Instant effectiveFrom,
        Instant effectiveUntil,
        String contentHash
    ) {
        public RateCardSnapshot {
            Objects.requireNonNull(rateCardVersionId, "rateCardVersionId");
            provider = requireText(provider, "provider");
            model = requireText(model, "model");
            currency = requireText(currency, "currency");
            if (inputTokenRate.signum() < 0 || outputTokenRate.signum() < 0) {
                throw new IllegalArgumentException("token rates must be non-negative");
            }
            Objects.requireNonNull(effectiveFrom, "effectiveFrom");
            if (effectiveUntil != null && !effectiveUntil.isAfter(effectiveFrom)) {
                throw new IllegalArgumentException("invalid rate-card interval");
            }
            contentHash = requireSha256(contentHash, "contentHash");
        }
    }

    public record AnnotationVote(
        UUID voteId,
        UUID unitId,
        String reviewerId,
        AnnotationRole role,
        String label,
        String rationale,
        UUID correctionOf,
        Instant submittedAt
    ) {
        public AnnotationVote {
            Objects.requireNonNull(voteId, "voteId");
            Objects.requireNonNull(unitId, "unitId");
            reviewerId = requireText(reviewerId, "reviewerId");
            Objects.requireNonNull(role, "role");
            label = requireText(label, "label");
            Objects.requireNonNull(submittedAt, "submittedAt");
        }
    }

    public record AnnotationUnitDesign(
        UUID unitId,
        String stratum,
        double inclusionProbability,
        String samplingUnitId,
        String clusterId,
        int samplingStage,
        String frozenInputHash
    ) {
        public AnnotationUnitDesign {
            Objects.requireNonNull(unitId, "unitId");
            stratum = requireText(stratum, "stratum");
            if (!(inclusionProbability > 0 && inclusionProbability <= 1)) {
                throw new IllegalArgumentException(
                    "inclusionProbability must be in (0,1]"
                );
            }
            samplingUnitId = requireText(samplingUnitId, "samplingUnitId");
            clusterId = requireText(clusterId, "clusterId");
            if (samplingStage <= 0) {
                throw new IllegalArgumentException("samplingStage must be positive");
            }
            frozenInputHash = requireSha256(frozenInputHash, "frozenInputHash");
        }
    }

    private static String requireEvaluatorCode(String value) {
        String code = requireText(value, "evaluatorCode");
        if (!code.matches("[A-Z][A-Z0-9_]{1,119}")) {
            throw new IllegalArgumentException("invalid evaluatorCode");
        }
        return code;
    }

    private static String requireSha256(String value, String field) {
        String digest = requireText(value, field);
        if (!digest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException(field + " must be lowercase SHA-256");
        }
        return digest;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    private static void requireFinite(Double value, String field) {
        if (value != null && !Double.isFinite(value)) {
            throw new IllegalArgumentException(field + " must be finite");
        }
    }

    private static void requireRate(double value, String field) {
        if (!Double.isFinite(value) || value < 0 || value > 1) {
            throw new IllegalArgumentException(field + " must be between 0 and 1");
        }
    }
}
