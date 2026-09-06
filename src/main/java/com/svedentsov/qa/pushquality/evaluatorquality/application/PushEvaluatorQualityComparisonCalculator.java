package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort.CalculatedComparison;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort.CalculationHeader;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort.EvidenceInput;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort.ItemProjection;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort.ObservationInput;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort.PairedEvidenceItem;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityCalculationPort.SliceProjection;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService.MandatorySliceFloor;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityRecommendationService.RecommendationInput;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.BinaryObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.BootstrapDifference;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PairedBinaryObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PairedCorrectness;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PairedTestResult;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PredictedClass;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ConfidenceInterval;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricEstimateV2;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.Recommendation;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.SourceEffect;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.TechnicalObservation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Server-authoritative paired comparison and recommendation calculator. */
@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.evaluator-quality",
    name = "commands-enabled",
    havingValue = "true"
)
public final class PushEvaluatorQualityComparisonCalculator {

    static final String CALCULATION_VERSION =
        "push-evaluator-quality-comparison-calculator-v2";
    private static final int MAX_ACTIONS_PER_POLL = 16;
    private static final Duration DEFAULT_POLL_TIMEOUT = Duration.ofSeconds(30);
    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushEvaluatorQualityComparisonCalculator.class
    );
    private static final Set<MetricCode> PAIRED_METRICS = Set.of(
        MetricCode.ACCURACY,
        MetricCode.PRECISION,
        MetricCode.RECALL,
        MetricCode.SPECIFICITY,
        MetricCode.FALSE_POSITIVE_RATE,
        MetricCode.FALSE_NEGATIVE_RATE,
        MetricCode.FALSE_DISCOVERY_RATE,
        MetricCode.COVERAGE,
        MetricCode.DECISION_COVERAGE,
        MetricCode.ABSTAIN_RATE,
        MetricCode.ERROR_RATE,
        MetricCode.MISSING_RATE,
        MetricCode.F1,
        MetricCode.F_BETA
    );

    private final PushEvaluatorQualityCalculationPort calculation;
    private final PushEvaluatorQualityStatistics statistics;
    private final PushEvaluatorQualityRecommendationService recommendations;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final ObjectMapper mapper;
    private final Clock clock;
    private final Duration pollTimeout;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushEvaluatorQualityComparisonCalculator(
        PushEvaluatorQualityCalculationPort calculation,
        ObjectMapper mapper
    ) {
        this(
            calculation,
            new PushEvaluatorQualityStatistics(),
            new PushEvaluatorQualityRecommendationService(),
            new PushEvaluatorQualityCanonicalizer(mapper),
            mapper,
            Clock.systemUTC()
        );
    }

    PushEvaluatorQualityComparisonCalculator(
        PushEvaluatorQualityCalculationPort calculation,
        PushEvaluatorQualityStatistics statistics,
        PushEvaluatorQualityRecommendationService recommendations,
        PushEvaluatorQualityCanonicalizer canonicalizer,
        ObjectMapper mapper,
        Clock clock
    ) {
        this(calculation, statistics, recommendations, canonicalizer, mapper, clock, DEFAULT_POLL_TIMEOUT);
    }

    PushEvaluatorQualityComparisonCalculator(
        PushEvaluatorQualityCalculationPort calculation,
        PushEvaluatorQualityStatistics statistics,
        PushEvaluatorQualityRecommendationService recommendations,
        PushEvaluatorQualityCanonicalizer canonicalizer,
        ObjectMapper mapper,
        Clock clock,
        Duration pollTimeout
    ) {
        this.calculation = Objects.requireNonNull(calculation, "calculation");
        this.statistics = Objects.requireNonNull(statistics, "statistics");
        this.recommendations = Objects.requireNonNull(
            recommendations, "recommendations"
        );
        this.canonicalizer = Objects.requireNonNull(
            canonicalizer, "canonicalizer"
        );
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.pollTimeout = Objects.requireNonNull(pollTimeout, "pollTimeout");
        if (pollTimeout.isZero() || pollTimeout.isNegative()) {
            throw new IllegalArgumentException("comparison poll timeout must be positive");
        }
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.evaluator-quality.calculator-poll-delay:PT2S}",
        initialDelayString = "${app.pushquality.evaluator-quality.calculator-initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        // Spring re-subscribes to this same publisher. Acquire/release per subscription,
        // including synchronous assembly errors, cancellation and an empty poll.
        return Mono.using(() -> polling.compareAndSet(false, true), acquired -> {
            if (!acquired) return Mono.empty();
            return Mono.defer(this::processAvailable)
                // Outside processOne's business-failure handler: cancellation of a read
                // or an uncertain store commit must not mark the comparison FAILED.
                // The next poll re-reads durable state; repository revision/CAS and
                // transaction boundaries still decide whether a projection can commit.
                .timeout(pollTimeout)
                .doOnError(error -> LOGGER.warn(
                    "Evaluator quality comparison calculator poll failed",
                    error
                ))
                .onErrorResume(ignored -> Mono.empty());
        }, acquired -> { if (acquired) polling.set(false); }, true);
    }

    public Mono<Void> processAvailable() {
        return drain(MAX_ACTIONS_PER_POLL);
    }

    public Mono<Boolean> processOne() {
        return calculation.findNextReady(
                PushEvaluatorQualityObservationProjector.PROJECTOR_VERSION,
                PushEvaluatorQualityObservationProjector.CALCULATOR_VERSION
            )
            .flatMap(header -> Mono.zip(
                    calculation.loadEvidence(header.comparisonId())
                        .collectList(),
                    calculation.loadObservations(
                        header.comparisonId(),
                        PushEvaluatorQualityObservationProjector
                            .PROJECTOR_VERSION,
                        PushEvaluatorQualityObservationProjector
                            .CALCULATOR_VERSION
                    ).collectList(),
                    calculation.loadItems(
                        header.comparisonId(), header.comparisonType(),
                        PushEvaluatorQualityObservationProjector
                            .PROJECTOR_VERSION,
                        PushEvaluatorQualityObservationProjector
                            .CALCULATOR_VERSION
                    ).collectList()
                )
                .map(values -> calculate(
                    header, values.getT1(), values.getT2(), values.getT3()
                ))
                .flatMap(value -> calculation.store(value, clock.instant()))
                .onErrorResume(error -> fail(header, error)))
            .defaultIfEmpty(false);
    }

    private Mono<Void> drain(int remaining) {
        if (remaining <= 0) return Mono.empty();
        return processOne().flatMap(processed -> processed
            ? drain(remaining - 1) : Mono.empty());
    }

    private Mono<Boolean> fail(
        CalculationHeader header,
        Throwable error
    ) {
        String code = error instanceof CalculationFailure typed
            ? typed.code : "COMPARISON_CALCULATION_FAILED";
        LOGGER.warn(
            "Evaluator quality calculation failed comparison_id={} code={}",
            header.comparisonId(), code, error
        );
        return calculation.fail(
            header.comparisonId(), header.aggregateRevision(), code,
            clock.instant()
        );
    }

    CalculatedComparison calculate(
        CalculationHeader header,
        List<EvidenceInput> evidenceValues,
        List<ObservationInput> observationValues,
        List<PairedEvidenceItem> rawItems
    ) {
        PolicyDraft policy = policy(header.policy());
        List<MetricCode> mandatoryMetrics = mandatoryMetrics(policy);
        validatePolicy(policy, mandatoryMetrics);

        Map<EvidenceSource, EvidenceInput> evidence = evidenceMap(
            evidenceValues
        );
        Map<EvidenceSource, Map<ComparisonSide, ObservationInput>> observations =
            observationMap(observationValues);
        boolean comparable = comparable(
            header, evidence, observations, observationValues
        );

        long seed = deterministicSeed(header, policy);
        List<SliceProjection> slices = new ArrayList<>();
        List<ItemProjection> items = new ArrayList<>();
        Map<EvidenceSource, List<PairedBinaryObservation>> paired =
            new EnumMap<>(EvidenceSource.class);
        Map<EvidenceSource, List<BinaryObservation>> candidateRows =
            new EnumMap<>(EvidenceSource.class);
        Map<EvidenceSource, List<BinaryObservation>> baselineRows =
            new EnumMap<>(EvidenceSource.class);
        boolean samplingDesignComplete = true;

        for (EvidenceSource source : EvidenceSource.values()) {
            EvidenceInput sourceEvidence = requiredEvidence(evidence, source);
            ObservationInput candidate = requiredObservation(
                observations, source, ComparisonSide.CANDIDATE
            );
            ObservationInput baseline = header.comparisonType()
                == ComparisonType.PAIR
                ? requiredObservation(
                    observations, source, ComparisonSide.BASELINE
                ) : null;
            UUID sliceId = deterministicId(
                "push-evaluator-quality-slice-v1:" + header.comparisonId()
                    + ":" + source
            );
            String sliceDigest = canonicalizer.sha256(Map.of(
                "version", CALCULATION_VERSION,
                "comparisonId", header.comparisonId(),
                "source", source,
                "datasetRevisionId", sourceEvidence.datasetRevisionId(),
                "populationFingerprint",
                    sourceEvidence.populationFingerprint(),
                "manifestDigest", sourceEvidence.manifestDigest(),
                "samplingDesignDigest", Objects.toString(
                    sourceEvidence.samplingDesignDigest(), ""
                )
            ));
            slices.add(new SliceProjection(
                sliceId, source, sourceEvidence.datasetId(),
                sourceEvidence.datasetRevisionId(),
                baseline == null ? null : baseline.observationId(),
                candidate.observationId(),
                baseline == null ? null : baseline.testRunId(),
                candidate.testRunId(), candidate.populationFingerprint(),
                candidate.manifestDigest(),
                sourceEvidence.samplingDesignDigest(), sliceDigest
            ));

            List<PairedBinaryObservation> sourcePairs = new ArrayList<>();
            List<BinaryObservation> sourceCandidateRows = new ArrayList<>();
            List<BinaryObservation> sourceBaselineRows = new ArrayList<>();
            for (PairedEvidenceItem raw : rawItems.stream()
                .filter(item -> item.source() == source)
                .toList()) {
                Optional<Boolean> oracle = oraclePositive(
                    raw.oracleSnapshot(), header.evaluatorCode(), policy
                );
                if (oracle.isEmpty()) continue;
                PredictedClass candidatePrediction = prediction(
                    raw.candidateStatus(), raw.candidatePrediction(),
                    raw.candidateErrorCode(), header.evaluatorCode(), policy
                );
                PredictedClass baselinePrediction = baseline == null
                    ? null : prediction(
                        raw.baselineStatus(), raw.baselinePrediction(),
                        raw.baselineErrorCode(), header.evaluatorCode(), policy
                    );
                double weight = 1.0;
                if (source == EvidenceSource.PRODUCTION) {
                    Double probability = raw.inclusionProbability();
                    if (probability == null || !Double.isFinite(probability)
                        || probability <= 0 || probability > 1
                        || raw.stratum() == null || raw.stratum().isBlank()
                        || raw.samplingUnitId() == null
                        || raw.samplingUnitId().isBlank()
                        || raw.clusterId() == null || raw.clusterId().isBlank()
                        || raw.samplingStage() == null
                        || raw.samplingStage() <= 0) {
                        samplingDesignComplete = false;
                    } else {
                        weight = 1.0 / probability;
                    }
                }
                boolean candidateCorrect = correct(
                    oracle.get(), candidatePrediction
                );
                Boolean baselineCorrect = baselinePrediction == null
                    ? null : correct(oracle.get(), baselinePrediction);
                String itemKey = raw.revisionItemId().toString();
                sourceCandidateRows.add(new BinaryObservation(
                    itemKey, oracle.get(), candidatePrediction, weight,
                    raw.stratum(), raw.clusterId()
                ));
                if (baselinePrediction != null) {
                    sourceBaselineRows.add(new BinaryObservation(
                        itemKey, oracle.get(), baselinePrediction, weight,
                        raw.stratum(), raw.clusterId()
                    ));
                }
                String transition = transition(
                    baselineCorrect, candidateCorrect,
                    baselinePrediction, candidatePrediction
                );
                Map<String, Object> refs = new LinkedHashMap<>();
                refs.put("revisionItemId", raw.revisionItemId());
                refs.put("datasetRevisionId", raw.datasetRevisionId());
                refs.put("candidateObservationId", candidate.observationId());
                refs.put("candidateEvidenceDigest", candidate.evidenceDigest());
                refs.put("oracleSnapshotHash", canonicalizer.sha256(
                    raw.oracleSnapshot()
                ));
                refs.put("candidatePredictionHash", canonicalizer.sha256(
                    raw.candidatePrediction()
                ));
                refs.put("stratum", Objects.toString(raw.stratum(), ""));
                refs.put("samplingUnitHash", canonicalizer.sha256(
                    Objects.toString(raw.samplingUnitId(), "")
                ));
                refs.put("clusterHash", canonicalizer.sha256(
                    Objects.toString(raw.clusterId(), "")
                ));
                refs.put("samplingStage", raw.samplingStage());
                if (baseline != null) {
                    refs.put("baselineObservationId", baseline.observationId());
                    refs.put("baselineEvidenceDigest", baseline.evidenceDigest());
                    refs.put("baselinePredictionHash", canonicalizer.sha256(
                        raw.baselinePrediction()
                    ));
                }
                JsonNode evidenceRefs = mapper.valueToTree(refs);
                String itemDigest = canonicalizer.sha256(refs);
                UUID itemId = deterministicId(
                    "push-evaluator-quality-comparison-item-v1:"
                        + sliceId + ":" + raw.revisionItemId()
                );
                items.add(new ItemProjection(
                    itemId, sliceId, source, raw.datasetRevisionId(),
                    raw.revisionItemId(), itemDigest, baselineCorrect,
                    candidateCorrect,
                    oracle.get() ? "POSITIVE" : "NEGATIVE",
                    baselinePrediction == null
                        ? null : baselinePrediction.name(),
                    candidatePrediction.name(),
                    classification(oracle.get(), candidatePrediction),
                    transition, evidenceRefs, weight
                ));
                if (baselinePrediction != null) {
                    sourcePairs.add(new PairedBinaryObservation(
                        itemKey, oracle.get(),
                        baselinePrediction, candidatePrediction, weight,
                        raw.stratum(), raw.clusterId()
                    ));
                }
            }
            paired.put(source, List.copyOf(sourcePairs));
            candidateRows.put(source, List.copyOf(sourceCandidateRows));
            baselineRows.put(source, List.copyOf(sourceBaselineRows));
            if (items.stream().filter(item -> item.source() == source).count()
                != candidate.eligibleRows()) {
                comparable = false;
            }
            if (baseline != null
                && sourceCandidateRows.size() != baseline.eligibleRows()) {
                comparable = false;
            }
        }

        List<SourceEffect> effects = effects(
            header, policy, mandatoryMetrics, observations, paired,
            candidateRows, baselineRows, evidence, seed
        );
        Map<EvidenceSource, TechnicalObservation> candidateTechnical =
            technical(observations, ComparisonSide.CANDIDATE);
        Map<EvidenceSource, TechnicalObservation> baselineTechnical =
            header.comparisonType() == ComparisonType.PAIR
                ? technical(observations, ComparisonSide.BASELINE) : Map.of();
        boolean labelQualityPassed = labelQualityPassed(
            policy,
            requiredObservation(
                observations, EvidenceSource.PRODUCTION,
                ComparisonSide.CANDIDATE
            )
        );
        int remainingLabels = evidence.values().stream()
            .mapToInt(EvidenceInput::remainingCount)
            .sum();
        boolean sufficient = samplingDesignComplete
            && statisticallySufficient(
                header, policy, mandatoryMetrics, evidence,
                observations, effects, candidateRows
            );

        Map<EvidenceSource, PairedTestResult> mcnemar = new EnumMap<>(
            EvidenceSource.class
        );
        if (header.comparisonType() == ComparisonType.PAIR) {
            paired.forEach((source, values) -> mcnemar.put(
                source,
                statistics.mcnemarExact(values.stream()
                    .map(value -> new PairedCorrectness(
                        value.itemKey(),
                        correct(
                            value.oraclePositive(),
                            value.baselinePrediction()
                        ),
                        correct(
                            value.oraclePositive(),
                            value.candidatePrediction()
                        ),
                        value.weight(), value.stratum(), value.clusterId()
                    ))
                    .toList())
            ));
        }

        Map<String, Object> metricCore = new LinkedHashMap<>();
        metricCore.put("calculationVersion", CALCULATION_VERSION);
        metricCore.put("canonicalizerVersion",
            PushEvaluatorQualityCanonicalizer.VERSION);
        metricCore.put("comparisonId", header.comparisonId());
        metricCore.put("policyVersionId", header.policyVersionId());
        metricCore.put("policyContentHash", header.policyContentHash());
        metricCore.put("evidence", evidence);
        metricCore.put("observations", observationValues.stream()
            .sorted(Comparator.comparing(ObservationInput::source)
                .thenComparing(ObservationInput::side))
            .toList());
        metricCore.put("effects", effects);
        metricCore.put("mcnemar", mcnemar);
        metricCore.put("itemDigests", items.stream()
            .map(ItemProjection::evidenceItemDigest).sorted().toList());
        metricCore.put("deterministicSeed", seed);
        String metricSnapshotHash = canonicalizer.sha256(metricCore);

        Recommendation provisional = recommendations.recommend(
            new RecommendationInput(
                header.policyVersionId(), header.comparisonType(), comparable,
                labelQualityPassed, sufficient, remainingLabels,
                policy.technicalPolicy(), baselineTechnical,
                candidateTechnical, effects, metricSnapshotHash
            )
        );
        Map<String, Object> contentCore = new LinkedHashMap<>(metricCore);
        contentCore.put("recommendationStatus", provisional.status());
        contentCore.put("recommendationReasons", provisional.reasonCodes());
        contentCore.put("technicalFindings",
            provisional.technicalFindings());
        contentCore.put("statisticallySufficient", sufficient);
        contentCore.put("labelQualityPassed", labelQualityPassed);
        contentCore.put("comparable", comparable);
        String contentHash = canonicalizer.sha256(contentCore);
        Recommendation recommendation = new Recommendation(
            provisional.status(), provisional.policyVersionId(),
            provisional.reasonCodes(), provisional.technicalFindings(),
            provisional.effects(), provisional.remainingLabels(), contentHash
        );

        Map<String, Object> snapshot = new LinkedHashMap<>(contentCore);
        snapshot.put("metricSnapshotHash", metricSnapshotHash);
        snapshot.put("contentHash", contentHash);
        snapshot.put("recommendation", recommendation);
        snapshot.put("projectorVersion",
            PushEvaluatorQualityObservationProjector.PROJECTOR_VERSION);
        snapshot.put("observationCalculatorVersion",
            PushEvaluatorQualityObservationProjector.CALCULATOR_VERSION);
        snapshot.put("statisticalMethodVersion",
            PushEvaluatorQualityObservationProjector
                .STATISTICAL_METHOD_VERSION);
        snapshot.put("rngAlgorithmVersion",
            PushEvaluatorQualityObservationProjector.RNG_ALGORITHM_VERSION);

        return new CalculatedComparison(
            header,
            slices.stream().sorted(Comparator.comparing(
                SliceProjection::source
            )).toList(),
            items.stream().sorted(Comparator
                .comparing(ItemProjection::source)
                .thenComparing(ItemProjection::revisionItemId))
                .toList(),
            recommendation, metricSnapshotHash, contentHash,
            mapper.valueToTree(snapshot)
        );
    }

    private List<SourceEffect> effects(
        CalculationHeader header,
        PolicyDraft policy,
        List<MetricCode> mandatoryMetrics,
        Map<EvidenceSource, Map<ComparisonSide, ObservationInput>> observations,
        Map<EvidenceSource, List<PairedBinaryObservation>> paired,
        Map<EvidenceSource, List<BinaryObservation>> candidateRows,
        Map<EvidenceSource, List<BinaryObservation>> baselineRows,
        Map<EvidenceSource, EvidenceInput> evidence,
        long seed
    ) {
        List<SourceEffect> result = new ArrayList<>();
        for (EvidenceSource source : EvidenceSource.values()) {
            ObservationInput candidate = requiredObservation(
                observations, source, ComparisonSide.CANDIDATE
            );
            ObservationInput baseline = header.comparisonType()
                == ComparisonType.PAIR
                ? requiredObservation(
                    observations, source, ComparisonSide.BASELINE
                ) : null;
            for (MetricCode metric : mandatoryMetrics) {
                MetricThreshold threshold = policy.thresholds().get(metric);
                MetricEstimateV2 candidateMetric = candidate.metrics()
                    .get(metric);
                MetricEstimateV2 baselineMetric = baseline == null
                    ? null : baseline.metrics().get(metric);
                result.add(effect(
                    source, "ALL", metric, threshold, candidateMetric,
                    baselineMetric, baseline == null ? List.of()
                        : paired.getOrDefault(source, List.of()),
                    header.comparisonType(), policy, seed,
                    metric == policy.primaryMetric()
                ));
            }
        }

        for (MandatorySliceFloor floor : policy.mandatorySliceFloors()) {
            for (EvidenceSource source : floor.sources().stream()
                .sorted().toList()) {
                List<BinaryObservation> candidateSlice = candidateRows
                    .getOrDefault(source, List.of()).stream()
                    .filter(row -> floor.sliceCode().equals(row.stratum()))
                    .toList();
                List<BinaryObservation> baselineSlice = baselineRows
                    .getOrDefault(source, List.of()).stream()
                    .filter(row -> floor.sliceCode().equals(row.stratum()))
                    .toList();
                MetricEstimateV2 candidateMetric = metricsForSlice(
                    source, candidateSlice, policy, evidence.get(source),
                    seed ^ Integer.toUnsignedLong(floor.sliceCode().hashCode())
                ).get(floor.metric());
                MetricEstimateV2 baselineMetric = header.comparisonType()
                    == ComparisonType.PAIR
                    ? metricsForSlice(
                        source, baselineSlice, policy, evidence.get(source),
                        seed ^ Integer.toUnsignedLong(
                            floor.sliceCode().hashCode()
                        ) ^ 0x5f3759dfL
                    ).get(floor.metric())
                    : null;
                List<PairedBinaryObservation> slicePairs = paired
                    .getOrDefault(source, List.of()).stream()
                    .filter(row -> floor.sliceCode().equals(row.stratum()))
                    .toList();
                result.add(effect(
                    source, floor.sliceCode(), floor.metric(),
                    floor.threshold(), candidateMetric, baselineMetric,
                    slicePairs, header.comparisonType(), policy,
                    seed ^ Integer.toUnsignedLong(floor.sliceCode().hashCode()),
                    false
                ));
            }
        }
        return result.stream()
            .sorted(Comparator.comparing(SourceEffect::source)
                .thenComparing(SourceEffect::sliceCode)
                .thenComparing(effect -> effect.metric().name()))
            .toList();
    }

    private SourceEffect effect(
        EvidenceSource source,
        String sliceCode,
        MetricCode metric,
        MetricThreshold threshold,
        MetricEstimateV2 candidateMetric,
        MetricEstimateV2 baselineMetric,
        List<PairedBinaryObservation> pairs,
        ComparisonType comparisonType,
        PolicyDraft policy,
        long seed,
        boolean primary
    ) {
        MetricStatus status = candidateMetric == null
            ? MetricStatus.UNAVAILABLE : candidateMetric.status();
        Double delta = null;
        ConfidenceInterval deltaInterval =
            ConfidenceInterval.unavailable("NOT_APPLICABLE");
        if (comparisonType == ComparisonType.PAIR
            && candidateMetric != null && baselineMetric != null
            && candidateMetric.status() == MetricStatus.DEFINED
            && baselineMetric.status() == MetricStatus.DEFINED
            && PAIRED_METRICS.contains(metric)) {
            List<PairedBinaryObservation> metricPairs =
                qualityScoreMetric(metric)
                    ? pairs.stream().filter(pair ->
                        qualityResultAvailable(pair.baselinePrediction())
                            && qualityResultAvailable(
                                pair.candidatePrediction()
                            )
                    ).toList()
                    : pairs;
            BootstrapDifference bootstrap = statistics.pairedMetricBootstrap(
                metricPairs, metric,
                policy.statisticalPolicy().bootstrapReplications(),
                policy.statisticalPolicy().confidenceLevel(),
                seed ^ source.ordinal() ^ metric.ordinal(),
                riskBeta(policy.riskMode())
            );
            status = bootstrap.status();
            delta = bootstrap.pointEstimate();
            deltaInterval = bootstrap.confidenceInterval();
        } else if (comparisonType == ComparisonType.PAIR) {
            status = MetricStatus.INSUFFICIENT_EVIDENCE;
            deltaInterval = ConfidenceInterval.unavailable(
                "PAIRED_EFFECT_NOT_AVAILABLE"
            );
        }
        return new SourceEffect(
            source, sliceCode, metric, status,
            candidateMetric == null
                ? direction(metric) : candidateMetric.direction(),
            baselineMetric == null ? null : baselineMetric.value(),
            candidateMetric == null ? null : candidateMetric.value(),
            candidateMetric == null
                ? ConfidenceInterval.unavailable("CANDIDATE_METRIC_MISSING")
                : candidateMetric.confidenceInterval(),
            delta, deltaInterval, threshold.absoluteFloor(),
            threshold.regressionMargin(), threshold.improvementMargin(),
            threshold.equivalenceHalfWidth(), primary, true
        );
    }

    private Map<MetricCode, MetricEstimateV2> metricsForSlice(
        EvidenceSource source,
        List<BinaryObservation> rows,
        PolicyDraft policy,
        EvidenceInput evidence,
        long seed
    ) {
        if (rows.isEmpty()) {
            return statistics.unweightedBinaryMetrics(
                rows,
                policy.statisticalPolicy().confidenceLevel(),
                policy.statisticalPolicy().bootstrapReplications(), seed,
                riskBeta(policy.riskMode())
            );
        }
        if (source == EvidenceSource.PRODUCTION) {
            return statistics.weightedBinaryMetrics(
                rows, policy.statisticalPolicy().confidenceLevel(),
                policy.statisticalPolicy().bootstrapReplications(), seed,
                evidence.samplingDesignDigest(), riskBeta(policy.riskMode())
            );
        }
        return statistics.unweightedBinaryMetrics(
            rows,
            policy.statisticalPolicy().confidenceLevel(),
            policy.statisticalPolicy().bootstrapReplications(), seed,
            riskBeta(policy.riskMode())
        );
    }

    private static Map<EvidenceSource, TechnicalObservation> technical(
        Map<EvidenceSource, Map<ComparisonSide, ObservationInput>> observations,
        ComparisonSide side
    ) {
        Map<EvidenceSource, TechnicalObservation> result = new EnumMap<>(
            EvidenceSource.class
        );
        for (EvidenceSource source : EvidenceSource.values()) {
            ObservationInput value = requiredObservation(
                observations, source, side
            );
            result.put(source, new TechnicalObservation(
                source, value.eligibleRows(), value.evaluatedRows(),
                value.decidedRows(), value.missingRows(), value.errorRows(),
                value.abstainedRows(), rate(value, MetricCode.COVERAGE,
                    value.evaluatedRows()),
                rate(value, MetricCode.DECISION_COVERAGE,
                    value.decidedRows()),
                rate(value, MetricCode.ABSTAIN_RATE,
                    value.abstainedRows()),
                value.costAttributionStatus(), value.metrics()
            ));
        }
        return Map.copyOf(result);
    }

    private static double rate(
        ObservationInput value,
        MetricCode code,
        int numerator
    ) {
        MetricEstimateV2 metric = value.metrics().get(code);
        if (metric != null && metric.status() == MetricStatus.DEFINED
            && metric.value() != null && Double.isFinite(metric.value())) {
            return Math.max(0, Math.min(1, metric.value()));
        }
        return value.eligibleRows() == 0 ? 0
            : (double) numerator / value.eligibleRows();
    }

    private static boolean statisticallySufficient(
        CalculationHeader header,
        PolicyDraft policy,
        List<MetricCode> mandatoryMetrics,
        Map<EvidenceSource, EvidenceInput> evidence,
        Map<EvidenceSource, Map<ComparisonSide, ObservationInput>> observations,
        List<SourceEffect> effects,
        Map<EvidenceSource, List<BinaryObservation>> candidateRows
    ) {
        for (EvidenceSource source : EvidenceSource.values()) {
            EvidenceInput sourceEvidence = requiredEvidence(evidence, source);
            if (!"READY".equals(sourceEvidence.labelStatus())
                || sourceEvidence.remainingCount() != 0
                || sourceEvidence.labeledCount() < sourceEvidence.targetCount()) {
                return false;
            }
            ObservationInput candidate = requiredObservation(
                observations, source, ComparisonSide.CANDIDATE
            );
            if (source == EvidenceSource.PRODUCTION
                && (sourceEvidence.effectiveSampleSize() == null
                    || sourceEvidence.effectiveSampleSize()
                        < sourceEvidence.targetCount())) {
                return false;
            }
            Double positive = denominator(candidate, MetricCode.RECALL);
            Double negative = denominator(candidate, MetricCode.SPECIFICITY);
            for (MetricCode metric : mandatoryMetrics) {
                MetricThreshold threshold = policy.thresholds().get(metric);
                MetricEstimateV2 estimate = candidate.metrics().get(metric);
                if (positive == null
                    || positive < threshold.minimumPositiveDenominator()
                    || negative == null
                    || negative < threshold.minimumNegativeDenominator()
                    || !zeroEventGuardPassed(estimate, threshold)) {
                    return false;
                }
            }
        }
        boolean aggregateEffectsSufficient = effects.stream()
            .filter(SourceEffect::mandatory)
            .filter(effect -> "ALL".equals(effect.sliceCode()))
            .allMatch(effect -> effectSufficient(
                effect, policy.thresholds().get(effect.metric()),
                header.comparisonType()
            ));
        if (!aggregateEffectsSufficient) return false;

        for (MandatorySliceFloor floor : policy.mandatorySliceFloors()) {
            for (EvidenceSource source : floor.sources()) {
                SourceEffect effect = effects.stream()
                    .filter(value -> value.source() == source)
                    .filter(value -> floor.sliceCode().equals(value.sliceCode()))
                    .filter(value -> value.metric() == floor.metric())
                    .findFirst().orElse(null);
                if (effect == null || !effectSufficient(
                    effect, floor.threshold(), header.comparisonType()
                )) return false;
                List<BinaryObservation> rows = candidateRows
                    .getOrDefault(source, List.of()).stream()
                    .filter(row -> floor.sliceCode().equals(row.stratum()))
                    .toList();
                long positives = rows.stream()
                    .filter(BinaryObservation::oraclePositive).count();
                long negatives = rows.size() - positives;
                if (positives < floor.threshold().minimumPositiveDenominator()
                    || negatives
                        < floor.threshold().minimumNegativeDenominator()) {
                    return false;
                }
                double denominator = relevantDenominator(rows, floor.metric());
                if (!zeroEventGuardPassed(
                    effect.candidate(), denominator, effect.direction(),
                    floor.threshold()
                )) return false;
            }
        }
        return true;
    }

    private static boolean effectSufficient(
        SourceEffect effect,
        MetricThreshold threshold,
        ComparisonType comparisonType
    ) {
        if (effect.status() != MetricStatus.DEFINED
            || effect.candidateInterval().lower() == null) return false;
        double candidateHalfWidth = (
            effect.candidateInterval().upper()
                - effect.candidateInterval().lower()
        ) / 2;
        if (candidateHalfWidth > threshold.maximumCiHalfWidth()) return false;
        if (comparisonType != ComparisonType.PAIR) return true;
        if (effect.deltaInterval().lower() == null) return false;
        double deltaHalfWidth = (
            effect.deltaInterval().upper() - effect.deltaInterval().lower()
        ) / 2;
        return deltaHalfWidth <= threshold.maximumCiHalfWidth();
    }

    private static boolean zeroEventGuardPassed(
        MetricEstimateV2 estimate,
        MetricThreshold threshold
    ) {
        return estimate != null && zeroEventGuardPassed(
            estimate.value(), estimate.denominator(), estimate.direction(),
            threshold
        );
    }

    static boolean zeroEventGuardPassed(
        Double value,
        Double denominator,
        com.svedentsov.qa.pushquality.evaluatorquality.domain
            .PushEvaluatorQualityContracts.MetricDirection direction,
        MetricThreshold threshold
    ) {
        if (value == null || denominator == null || denominator <= 0
            || direction != com.svedentsov.qa.pushquality.evaluatorquality.domain
                .PushEvaluatorQualityContracts.MetricDirection.LOWER_IS_BETTER
            || Double.compare(value, 0.0) != 0) return true;
        return Math.min(1.0, 3.0 / denominator)
            <= threshold.maximumCiHalfWidth();
    }

    private static double relevantDenominator(
        List<BinaryObservation> rows,
        MetricCode metric
    ) {
        return switch (metric) {
            case RECALL, FALSE_NEGATIVE_RATE -> rows.stream()
                .filter(BinaryObservation::oraclePositive).count();
            case SPECIFICITY, FALSE_POSITIVE_RATE -> rows.stream()
                .filter(row -> !row.oraclePositive()).count();
            case PRECISION, FALSE_DISCOVERY_RATE -> rows.stream()
                .filter(row -> row.prediction() == PredictedClass.POSITIVE)
                .count();
            default -> rows.size();
        };
    }

    private static Double denominator(
        ObservationInput value,
        MetricCode metric
    ) {
        MetricEstimateV2 estimate = value.metrics().get(metric);
        return estimate == null ? null : estimate.denominator();
    }

    private static boolean labelQualityPassed(
        PolicyDraft policy,
        ObservationInput production
    ) {
        MetricEstimateV2 alpha = production.metrics().get(
            MetricCode.KRIPPENDORFF_ALPHA
        );
        if (alpha == null || alpha.status() != MetricStatus.DEFINED
            || alpha.confidenceInterval().lower() == null) return false;
        double halfWidth = (
            alpha.confidenceInterval().upper()
                - alpha.confidenceInterval().lower()
        ) / 2;
        return alpha.confidenceInterval().lower()
            >= policy.statisticalPolicy().agreementAlphaLowerBound()
            && halfWidth <= policy.statisticalPolicy()
                .agreementMaximumCiHalfWidth();
    }

    private static boolean comparable(
        CalculationHeader header,
        Map<EvidenceSource, EvidenceInput> evidence,
        Map<EvidenceSource, Map<ComparisonSide, ObservationInput>> observations,
        List<ObservationInput> flat
    ) {
        int expected = header.comparisonType() == ComparisonType.PAIR ? 4 : 2;
        if (evidence.size() != 2 || flat.size() != expected) return false;
        for (EvidenceSource source : EvidenceSource.values()) {
            EvidenceInput ref = evidence.get(source);
            Map<ComparisonSide, ObservationInput> sides = observations.get(source);
            if (ref == null || sides == null) return false;
            ObservationInput candidate = sides.get(ComparisonSide.CANDIDATE);
            ObservationInput baseline = sides.get(ComparisonSide.BASELINE);
            if (candidate == null
                || !matches(ref, candidate)
                || !header.candidateVersionId().equals(
                    candidate.evaluatorVersionId()
                )
                || !header.candidateArtifactDigest().equals(
                    candidate.artifactDigest()
                )) return false;
            if (header.comparisonType() == ComparisonType.PAIR
                && (baseline == null || !matches(ref, baseline)
                    || !header.baselineVersionId().equals(
                        baseline.evaluatorVersionId()
                    )
                    || !header.baselineArtifactDigest().equals(
                        baseline.artifactDigest()
                    ))) return false;
            if (header.comparisonType() == ComparisonType.INITIAL_BASELINE
                && baseline != null) return false;
        }
        return true;
    }

    private static boolean matches(
        EvidenceInput evidence,
        ObservationInput observation
    ) {
        return evidence.datasetId().equals(observation.datasetId())
            && evidence.datasetRevisionId().equals(
                observation.datasetRevisionId()
            )
            && evidence.populationFingerprint().equals(
                observation.populationFingerprint()
            )
            && evidence.manifestDigest().equals(observation.manifestDigest())
            && Objects.equals(
                evidence.samplingDesignDigest(),
                observation.samplingDesignDigest()
            );
    }

    private PolicyDraft policy(JsonNode value) {
        try {
            return mapper.convertValue(value, PolicyDraft.class);
        } catch (RuntimeException error) {
            throw failure("POLICY_SNAPSHOT_INVALID", error);
        }
    }

    private static List<MetricCode> mandatoryMetrics(PolicyDraft policy) {
        LinkedHashSet<MetricCode> metrics = new LinkedHashSet<>();
        metrics.add(policy.primaryMetric());
        metrics.addAll(policy.guardMetrics());
        return List.copyOf(metrics);
    }

    private static void validatePolicy(
        PolicyDraft policy,
        List<MetricCode> mandatoryMetrics
    ) {
        if (policy.taskType()
            != com.svedentsov.qa.pushquality.evaluatorquality.domain
                .PushEvaluatorQualityContracts.TaskType.BINARY) {
            throw failure("POLICY_TASK_TYPE_NOT_IMPLEMENTED_FAIL_CLOSED");
        }
        if (!policy.requiredSources().containsAll(Set.of(
            EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION
        ))) throw failure("POLICY_REQUIRED_SOURCES_INCOMPLETE");
        if (!policy.thresholds().keySet().containsAll(mandatoryMetrics)) {
            throw failure("POLICY_MANDATORY_THRESHOLDS_INCOMPLETE");
        }
        if (!policy.statisticalPolicy().minimumDetectableDeltas()
            .keySet().containsAll(mandatoryMetrics)) {
            throw failure("POLICY_MANDATORY_MDE_INCOMPLETE");
        }
        if (!PAIRED_METRICS.containsAll(mandatoryMetrics)) {
            throw failure("POLICY_METRIC_NOT_SUPPORTED_FOR_PAIRED_BINARY");
        }
        if (mandatoryMetrics.contains(MetricCode.F_BETA)
            && policy.riskMode()
                == com.svedentsov.qa.pushquality.evaluatorquality.domain
                    .PushEvaluatorQualityContracts.RiskMode.BALANCED) {
            throw failure("POLICY_F_BETA_RISK_MODE_INVALID");
        }
        for (MandatorySliceFloor floor : policy.mandatorySliceFloors()) {
            if (!policy.requiredSources().containsAll(floor.sources())) {
                throw failure("POLICY_MANDATORY_SLICE_SOURCE_INVALID");
            }
            if (!PAIRED_METRICS.contains(floor.metric())) {
                throw failure("POLICY_MANDATORY_SLICE_METRIC_UNSUPPORTED");
            }
        }
    }

    private static double riskBeta(
        com.svedentsov.qa.pushquality.evaluatorquality.domain
            .PushEvaluatorQualityContracts.RiskMode riskMode
    ) {
        return switch (riskMode) {
            case BALANCED -> 1.0;
            case FN_SENSITIVE -> 2.0;
            case FP_SENSITIVE -> 0.5;
        };
    }

    private static Map<EvidenceSource, EvidenceInput> evidenceMap(
        List<EvidenceInput> values
    ) {
        Map<EvidenceSource, EvidenceInput> result = new EnumMap<>(
            EvidenceSource.class
        );
        for (EvidenceInput value : values) {
            if (result.putIfAbsent(value.source(), value) != null) {
                throw failure("DUPLICATE_COMPARISON_EVIDENCE_SOURCE");
            }
        }
        return result;
    }

    private static Map<EvidenceSource, Map<ComparisonSide, ObservationInput>>
    observationMap(List<ObservationInput> values) {
        Map<EvidenceSource, Map<ComparisonSide, ObservationInput>> result =
            new EnumMap<>(EvidenceSource.class);
        for (ObservationInput value : values) {
            Map<ComparisonSide, ObservationInput> sides = result
                .computeIfAbsent(
                    value.source(), ignored -> new EnumMap<>(
                        ComparisonSide.class
                    )
                );
            if (sides.putIfAbsent(value.side(), value) != null) {
                throw failure("DUPLICATE_COMPARISON_OBSERVATION_SIDE");
            }
        }
        return result;
    }

    private static EvidenceInput requiredEvidence(
        Map<EvidenceSource, EvidenceInput> values,
        EvidenceSource source
    ) {
        EvidenceInput result = values.get(source);
        if (result == null) throw failure(
            "MANDATORY_" + source + "_EVIDENCE_MISSING"
        );
        return result;
    }

    private static ObservationInput requiredObservation(
        Map<EvidenceSource, Map<ComparisonSide, ObservationInput>> values,
        EvidenceSource source,
        ComparisonSide side
    ) {
        Map<ComparisonSide, ObservationInput> sourceValues = values.get(source);
        ObservationInput result = sourceValues == null
            ? null : sourceValues.get(side);
        if (result == null) throw failure(
            "MANDATORY_" + source + "_" + side + "_OBSERVATION_MISSING"
        );
        return result;
    }

    private static Optional<Boolean> oraclePositive(
        JsonNode oracle,
        String evaluatorCode,
        PolicyDraft policy
    ) {
        JsonNode expectation = oracle.path("evaluatorExpectations")
            .path(evaluatorCode);
        if (expectation.isMissingNode() || expectation.isNull()) {
            return Optional.empty();
        }
        OutcomeClass outcome = outcome(
            policy, requiredDecision(expectation)
        );
        return outcome == OutcomeClass.ABSTAINED
            ? Optional.empty()
            : Optional.of(outcome == OutcomeClass.POSITIVE);
    }

    private static PredictedClass prediction(
        String status,
        JsonNode prediction,
        String errorCode,
        String evaluatorCode,
        PolicyDraft policy
    ) {
        if (status == null || "MISSING".equals(status)) {
            return PredictedClass.MISSING;
        }
        if ("FAILED".equals(status) || errorCode != null) {
            return PredictedClass.ERROR;
        }
        JsonNode value = prediction == null
            ? null : prediction.path(evaluatorCode);
        if (value == null || value.isMissingNode() || value.isNull()
            || value.path("decision").isMissingNode()) {
            return PredictedClass.MISSING;
        }
        return switch (outcome(policy, value)) {
            case POSITIVE -> PredictedClass.POSITIVE;
            case NEGATIVE -> PredictedClass.NEGATIVE;
            case ABSTAINED -> PredictedClass.ABSTAIN;
        };
    }

    private static OutcomeClass outcome(PolicyDraft policy, JsonNode value) {
        String raw = requiredDecision(value);
        JsonNode score = value.path("score");
        if ("ABSTAIN".equals(normalize(raw)) && score.isNumber()) {
            var mapping = policy.numericOutcomeMapping();
            if (mapping == null) {
                throw failure("POLICY_NUMERIC_OUTCOME_MAPPING_REQUIRED");
            }
            double numeric = score.doubleValue();
            if (!Double.isFinite(numeric) || numeric < 0 || numeric > 1) {
                throw failure("EVALUATOR_NUMERIC_SCORE_INVALID");
            }
            return mappedOutcome(numeric < mapping.threshold()
                ? mapping.belowThreshold()
                : mapping.atOrAboveThreshold());
        }
        return outcome(policy, raw);
    }

    private static OutcomeClass outcome(PolicyDraft policy, String value) {
        String key = normalize(value);
        String mapped = policy.outcomeMapping().entrySet().stream()
            .filter(entry -> normalize(entry.getKey()).equals(key))
            .map(Map.Entry::getValue)
            .findFirst()
            .orElse(null);
        if (mapped == null) throw failure("POLICY_OUTCOME_MAPPING_INCOMPLETE");
        return mappedOutcome(mapped);
    }

    private static OutcomeClass mappedOutcome(String mapped) {
        return switch (normalize(mapped)) {
            case "POSITIVE" -> OutcomeClass.POSITIVE;
            case "NEGATIVE" -> OutcomeClass.NEGATIVE;
            case "ABSTAIN", "ABSTAINED", "NOT_APPLICABLE" ->
                OutcomeClass.ABSTAINED;
            default -> throw failure("POLICY_OUTCOME_MAPPING_INVALID");
        };
    }

    private static String requiredDecision(JsonNode value) {
        JsonNode decision = value.path("decision");
        if (!decision.isTextual() || decision.asText().isBlank()) {
            throw failure("EVALUATOR_OUTCOME_MISSING");
        }
        return decision.asText();
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private static boolean correct(
        boolean oraclePositive,
        PredictedClass prediction
    ) {
        return oraclePositive && prediction == PredictedClass.POSITIVE
            || !oraclePositive && prediction == PredictedClass.NEGATIVE;
    }

    private static String transition(
        Boolean baselineCorrect,
        boolean candidateCorrect,
        PredictedClass baselinePrediction,
        PredictedClass candidatePrediction
    ) {
        if (baselineCorrect == null) return null;
        if (baselinePrediction == PredictedClass.ERROR
            || candidatePrediction == PredictedClass.ERROR) return "ERROR";
        if (baselinePrediction == PredictedClass.MISSING
            || candidatePrediction == PredictedClass.MISSING) return "MISSING";
        if (baselineCorrect && candidateCorrect) return "STAYED_CORRECT";
        if (baselineCorrect) return "REGRESSED";
        if (candidateCorrect) return "IMPROVED";
        return "STAYED_INCORRECT";
    }

    private static boolean qualityResultAvailable(PredictedClass prediction) {
        return prediction != PredictedClass.MISSING
            && prediction != PredictedClass.ERROR;
    }

    private static boolean qualityScoreMetric(MetricCode metric) {
        return switch (metric) {
            case COVERAGE, DECISION_COVERAGE, ABSTAIN_RATE,
                 ERROR_RATE, MISSING_RATE -> false;
            default -> true;
        };
    }

    private static String classification(
        boolean oraclePositive,
        PredictedClass prediction
    ) {
        return switch (prediction) {
            case ERROR -> "ERROR";
            case MISSING -> "MISSING";
            case ABSTAIN -> "ABSTAINED";
            case POSITIVE -> oraclePositive
                ? "TRUE_POSITIVE" : "FALSE_POSITIVE";
            case NEGATIVE -> oraclePositive
                ? "FALSE_NEGATIVE" : "TRUE_NEGATIVE";
        };
    }

    private static com.svedentsov.qa.pushquality.evaluatorquality.domain
        .PushEvaluatorQualityContracts.MetricDirection direction(
        MetricCode metric
    ) {
        return switch (metric) {
            case FALSE_POSITIVE_RATE, FALSE_NEGATIVE_RATE,
                 FALSE_DISCOVERY_RATE, ABSTAIN_RATE, ERROR_RATE,
                 MISSING_RATE -> com.svedentsov.qa.pushquality
                    .evaluatorquality.domain.PushEvaluatorQualityContracts
                    .MetricDirection.LOWER_IS_BETTER;
            default -> com.svedentsov.qa.pushquality.evaluatorquality.domain
                .PushEvaluatorQualityContracts.MetricDirection.HIGHER_IS_BETTER;
        };
    }

    private static long deterministicSeed(
        CalculationHeader header,
        PolicyDraft policy
    ) {
        String hash = PushEvaluatorQualityPolicyService.sha256Text(
            "push-evaluator-quality-comparison-seed-v1:"
                + header.comparisonId() + ":" + header.policyVersionId()
        );
        return Long.parseUnsignedLong(hash.substring(0, 16), 16)
            ^ policy.statisticalPolicy().deterministicSeed();
    }

    private static UUID deterministicId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static CalculationFailure failure(String code) {
        return new CalculationFailure(code, null);
    }

    private static CalculationFailure failure(
        String code,
        Throwable cause
    ) {
        return new CalculationFailure(code, cause);
    }

    private enum OutcomeClass { POSITIVE, NEGATIVE, ABSTAINED }

    private static final class CalculationFailure extends RuntimeException {
        private final String code;

        private CalculationFailure(String code, Throwable cause) {
            super(code, cause);
            this.code = code;
        }
    }
}
