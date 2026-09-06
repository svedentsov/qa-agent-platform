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
    .PushEvaluatorQualityPolicyService.MandatorySliceFloor;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService.NumericOutcomeMapping;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPolicyService.PolicyDraft;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PredictedClass;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonPurpose;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ConfidenceInterval;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.CostAttributionStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvidenceSource;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricCode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricDirection;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricEstimateV2;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.MetricThreshold;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.RecommendationStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.RiskMode;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.StatisticalPolicy;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.TaskType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.TechnicalPolicy;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PushEvaluatorQualityComparisonCalculatorTest {

    private static final Instant NOW = Instant.parse("2026-08-30T10:15:30Z");
    private final ObjectMapper mapper = new ObjectMapper();
    private final PushEvaluatorQualityStatistics statistics =
        new PushEvaluatorQualityStatistics();
    private final PushEvaluatorQualityComparisonCalculator calculator =
        new PushEvaluatorQualityComparisonCalculator(
            new NoopPort(),
            statistics,
            new PushEvaluatorQualityRecommendationService(),
            new PushEvaluatorQualityCanonicalizer(mapper),
            mapper,
            Clock.fixed(NOW, ZoneOffset.UTC)
        );

    @Test
    void timedOutReadCancelsUpstreamAndReleasesTheReusableScheduledPublisher() {
        var reads = new AtomicInteger();
        var cancellations = new AtomicInteger();
        var port = new NoopPort() {
            @Override public Mono<CalculationHeader> findNextReady(String projector, String calculatorVersion) {
                return reads.incrementAndGet() == 1
                    ? Mono.<CalculationHeader>never().doOnCancel(cancellations::incrementAndGet) : Mono.empty();
            }
        };
        var scheduled = pollingCalculator(port).poll(); // Spring reuses this publisher, not a fresh poll() invocation.
        StepVerifier.withVirtualTime(() -> scheduled.then(Mono.defer(() -> {
                assertThat(cancellations).hasValue(1);
                return scheduled;
            })))
            .then(() -> {
                StepVerifier.create(scheduled).verifyComplete(); // Concurrent subscriber must not release another owner's guard.
                assertThat(reads).hasValue(1);
            })
            .thenAwait(Duration.ofSeconds(30)).verifyComplete();
        assertThat(reads).hasValue(2);
        assertThat(cancellations).hasValue(1);
    }

    @Test
    void synchronousAndReactiveReadErrorsReleaseBeforeNextScheduledSubscription() {
        var reads = new AtomicInteger();
        var port = new NoopPort() {
            @Override public Mono<CalculationHeader> findNextReady(String projector, String calculatorVersion) {
                return switch (reads.incrementAndGet()) {
                    case 1 -> throw new IllegalStateException("fixture synchronous assembly failure");
                    case 2 -> Mono.error(new IllegalStateException("fixture reactive read failure"));
                    default -> Mono.empty();
                };
            }
        };
        var scheduled = pollingCalculator(port).poll();
        StepVerifier.create(scheduled.then(scheduled).then(scheduled)).verifyComplete();
        assertThat(reads).hasValue(3);
    }

    @Test
    void callerCancellationReleasesPollAndCancelsOutstandingRead() {
        var reads = new AtomicInteger();
        var cancellations = new AtomicInteger();
        var port = new NoopPort() {
            @Override public Mono<CalculationHeader> findNextReady(String projector, String calculatorVersion) {
                return reads.incrementAndGet() == 1
                    ? Mono.<CalculationHeader>never().doOnCancel(cancellations::incrementAndGet) : Mono.empty();
            }
        };
        var scheduled = pollingCalculator(port).poll();
        StepVerifier.create(scheduled).thenCancel().verify();
        StepVerifier.create(scheduled).verifyComplete();
        assertThat(reads).hasValue(2);
        assertThat(cancellations).hasValue(1);
    }

    @Test
    void timedOutStoreDoesNotFailComparisonAndNextPollReReadsAndStoresSameProjection() throws Exception {
        var port = mock(PushEvaluatorQualityCalculationPort.class);
        var header = header(ComparisonType.PAIR);
        when(port.findNextReady(anyString(), anyString())).thenReturn(Mono.just(header), Mono.just(header), Mono.empty());
        when(port.loadEvidence(header.comparisonId())).thenReturn(Flux.fromIterable(evidence()));
        when(port.loadObservations(eq(header.comparisonId()), anyString(), anyString()))
            .thenReturn(Flux.fromIterable(observations(ComparisonType.PAIR)));
        when(port.loadItems(eq(header.comparisonId()), eq(ComparisonType.PAIR), anyString(), anyString()))
            .thenReturn(Flux.fromIterable(items(ComparisonType.PAIR, true)));
        var cancellations = new AtomicInteger();
        when(port.store(any(), eq(NOW))).thenReturn(Mono.<Boolean>never().doOnCancel(cancellations::incrementAndGet), Mono.just(true));
        var scheduled = pollingCalculator(port).poll();
        StepVerifier.withVirtualTime(() -> scheduled.then(scheduled))
            .thenAwait(Duration.ofSeconds(30)).verifyComplete();
        assertThat(cancellations).hasValue(1);
        var stored = org.mockito.ArgumentCaptor.forClass(CalculatedComparison.class);
        verify(port, times(2)).store(stored.capture(), eq(NOW));
        assertThat(stored.getAllValues().get(0).contentHash()).isEqualTo(stored.getAllValues().get(1).contentHash());
        verify(port, times(3)).findNextReady(anyString(), anyString());
        verify(port, never()).fail(any(), anyLong(), anyString(), any());
    }

    private PushEvaluatorQualityComparisonCalculator pollingCalculator(PushEvaluatorQualityCalculationPort port) {
        return new PushEvaluatorQualityComparisonCalculator(port, statistics,
            new PushEvaluatorQualityRecommendationService(), new PushEvaluatorQualityCanonicalizer(mapper), mapper,
            Clock.fixed(NOW, ZoneOffset.UTC), Duration.ofSeconds(30));
    }

    @Test
    void pairCalculationIsDeterministicAndKeepsBothSourcesSeparate()
        throws Exception {
        CalculationHeader header = header(ComparisonType.PAIR);
        List<EvidenceInput> evidence = evidence();
        List<ObservationInput> observations = observations(
            ComparisonType.PAIR
        );
        List<PairedEvidenceItem> items = items(ComparisonType.PAIR, true);

        CalculatedComparison first = calculator.calculate(
            header, evidence, observations, items
        );
        CalculatedComparison second = calculator.calculate(
            header, evidence, observations, items
        );

        assertThat(first.metricSnapshotHash())
            .isEqualTo(second.metricSnapshotHash());
        assertThat(first.contentHash()).isEqualTo(second.contentHash());
        assertThat(first.recommendationSnapshot())
            .isEqualTo(second.recommendationSnapshot());
        assertThat(first.recommendation().contentHash())
            .isEqualTo(first.contentHash());
        assertThat(first.slices()).extracting(value -> value.source())
            .containsExactly(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION);
        assertThat(first.items()).hasSize(8);
        assertThat(first.recommendation().effects())
            .extracting(value -> value.source())
            .containsExactly(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION);
    }

    @Test
    void failedAndMissingPairsAreExcludedFromQualityDeltaAndStayTechnical()
        throws Exception {
        List<PairedEvidenceItem> values = new ArrayList<>(
            items(ComparisonType.PAIR, true)
        );
        List<Integer> golden = java.util.stream.IntStream
            .range(0, values.size())
            .filter(index -> values.get(index).source() == EvidenceSource.GOLDEN)
            .boxed()
            .toList();
        PairedEvidenceItem failed = values.get(golden.get(0));
        values.set(golden.get(0), new PairedEvidenceItem(
            failed.source(), failed.datasetRevisionId(),
            failed.revisionItemId(), failed.oracleSnapshot(),
            failed.baselineStatus(), failed.baselinePrediction(),
            failed.baselineErrorCode(), "FAILED", failed.candidatePrediction(),
            "PROVIDER_TIMEOUT", failed.stratum(), failed.samplingUnitId(),
            failed.clusterId(), failed.samplingStage(),
            failed.inclusionProbability()
        ));
        PairedEvidenceItem missing = values.get(golden.get(1));
        values.set(golden.get(1), new PairedEvidenceItem(
            missing.source(), missing.datasetRevisionId(),
            missing.revisionItemId(), missing.oracleSnapshot(),
            missing.baselineStatus(), missing.baselinePrediction(),
            missing.baselineErrorCode(), "MISSING", null, null,
            missing.stratum(), missing.samplingUnitId(), missing.clusterId(),
            missing.samplingStage(), missing.inclusionProbability()
        ));

        CalculatedComparison result = calculator.calculate(
            header(ComparisonType.PAIR), evidence(),
            observations(ComparisonType.PAIR), values
        );

        assertThat(result.items())
            .filteredOn(item -> item.source() == EvidenceSource.GOLDEN)
            .extracting(ItemProjection::transitionCode)
            .containsExactly(
                "ERROR", "MISSING", "STAYED_CORRECT", "IMPROVED"
            );
        assertThat(result.recommendation().effects())
            .filteredOn(effect -> effect.source() == EvidenceSource.GOLDEN
                && effect.metric() == MetricCode.ACCURACY)
            .singleElement()
            .satisfies(effect -> {
                assertThat(effect.delta()).isEqualTo(0.5);
                assertThat(effect.deltaInterval().lower()).isNotNull();
                assertThat(effect.deltaInterval().upper()).isNotNull();
            });
    }

    @Test
    void initialBaselineCrossingFloorIsInsufficientWithoutDeltaStatus()
        throws Exception {
        CalculatedComparison result = calculator.calculate(
            header(ComparisonType.INITIAL_BASELINE),
            evidence(),
            observations(ComparisonType.INITIAL_BASELINE),
            items(ComparisonType.INITIAL_BASELINE, true)
        );

        assertThat(result.recommendation().status())
            .isEqualTo(RecommendationStatus.INSUFFICIENT_EVIDENCE);
        assertThat(result.recommendation().reasonCodes())
            .containsExactly("ABSOLUTE_FLOOR_NOT_DEMONSTRATED");
        assertThat(result.recommendation().effects())
            .allSatisfy(effect -> {
                assertThat(effect.baseline()).isNull();
                assertThat(effect.delta()).isNull();
                assertThat(effect.deltaInterval().lower()).isNull();
            });
        assertThat(result.items()).allSatisfy(item -> {
            assertThat(item.baselineCorrect()).isNull();
            assertThat(item.transitionCode()).isNull();
        });
    }

    @Test
    void balancedF1CanSatisfyInitialGoldenAndProductionEvidenceGates()
        throws Exception {
        PolicyDraft f1Policy = f1Policy();

        CalculatedComparison result = calculator.calculate(
            header(ComparisonType.INITIAL_BASELINE, f1Policy),
            evidence(),
            observations(ComparisonType.INITIAL_BASELINE),
            items(ComparisonType.INITIAL_BASELINE, true)
        );

        assertThat(result.recommendation().status())
            .isEqualTo(RecommendationStatus.INITIAL_BASELINE_READY);
        assertThat(result.recommendation().effects())
            .filteredOn(effect -> effect.metric() == MetricCode.F1)
            .hasSize(2)
            .allSatisfy(effect -> {
                assertThat(effect.candidateInterval().lower()).isNotNull();
                assertThat(effect.candidateInterval().upper()).isNotNull();
            });
        assertThat(result.recommendation().effects())
            .filteredOn(effect -> effect.source() == EvidenceSource.GOLDEN)
            .singleElement()
            .satisfies(effect -> assertThat(
                effect.candidateInterval().method()
            ).isEqualTo(
                "UNWEIGHTED_STRATIFIED_PSU_PERCENTILE_BOOTSTRAP"
            ));
    }

    @Test
    void lostProductionInclusionProbabilityFailsClosedAsInsufficient()
        throws Exception {
        CalculatedComparison result = calculator.calculate(
            header(ComparisonType.PAIR), evidence(),
            observations(ComparisonType.PAIR),
            items(ComparisonType.PAIR, false)
        );

        assertThat(result.recommendation().status())
            .isEqualTo(RecommendationStatus.INSUFFICIENT_EVIDENCE);
    }

    @Test
    void lostProductionPsuOrSamplingStageFailsClosedAsInsufficient()
        throws Exception {
        List<PairedEvidenceItem> broken = new ArrayList<>(
            items(ComparisonType.PAIR, true)
        );
        int index = java.util.stream.IntStream.range(0, broken.size())
            .filter(value -> broken.get(value).source() == EvidenceSource.PRODUCTION)
            .findFirst().orElseThrow();
        PairedEvidenceItem source = broken.get(index);
        broken.set(index, new PairedEvidenceItem(
            source.source(), source.datasetRevisionId(), source.revisionItemId(),
            source.oracleSnapshot(), source.baselineStatus(),
            source.baselinePrediction(), source.baselineErrorCode(),
            source.candidateStatus(), source.candidatePrediction(),
            source.candidateErrorCode(), source.stratum(), null,
            source.clusterId(), null, source.inclusionProbability()
        ));

        CalculatedComparison result = calculator.calculate(
            header(ComparisonType.PAIR), evidence(),
            observations(ComparisonType.PAIR), broken
        );

        assertThat(result.recommendation().status())
            .isEqualTo(RecommendationStatus.INSUFFICIENT_EVIDENCE);
    }

    @Test
    void missingMandatoryRiskSliceCannotBeHiddenByAggregateMetrics()
        throws Exception {
        PolicyDraft base = policy();
        MetricThreshold sliceThreshold = new MetricThreshold(
            MetricCode.ACCURACY, 0.80, 0.05, 0.05,
            0.10, 1.0, 1, 1
        );
        PolicyDraft sliced = new PolicyDraft(
            base.taskType(), base.riskMode(), base.primaryMetric(),
            base.guardMetrics(), base.requiredSources(), base.outcomeMapping(),
            base.thresholds(), base.technicalPolicy(), base.statisticalPolicy(),
            List.of(new MandatorySliceFloor(
                "rare-risk", Set.of(EvidenceSource.PRODUCTION),
                MetricCode.ACCURACY, sliceThreshold, 0.05
            )),
            base.numericOutcomeMapping()
        );

        CalculatedComparison result = calculator.calculate(
            header(ComparisonType.PAIR, sliced), evidence(),
            observations(ComparisonType.PAIR),
            items(ComparisonType.PAIR, true)
        );

        assertThat(result.recommendation().status())
            .isEqualTo(RecommendationStatus.INSUFFICIENT_EVIDENCE);
        assertThat(result.recommendation().effects())
            .anySatisfy(effect -> {
                assertThat(effect.source()).isEqualTo(EvidenceSource.PRODUCTION);
                assertThat(effect.sliceCode()).isEqualTo("rare-risk");
                assertThat(effect.metric()).isEqualTo(MetricCode.ACCURACY);
                assertThat(effect.status())
                    .isEqualTo(com.svedentsov.qa.pushquality.evaluatorquality
                        .domain.PushEvaluatorQualityContracts.MetricStatus
                        .INSUFFICIENT_EVIDENCE);
            });
    }

    @Test
    void zeroEventRateUsesRuleOfThreeBeforeClaimingSufficiency() {
        MetricThreshold threshold = new MetricThreshold(
            MetricCode.FALSE_POSITIVE_RATE, 0.10, 0.02, 0.02,
            0.02, 0.10, 1, 1
        );

        assertThat(PushEvaluatorQualityComparisonCalculator
            .zeroEventGuardPassed(
                0.0, 20.0, MetricDirection.LOWER_IS_BETTER, threshold
            )).isFalse();
        assertThat(PushEvaluatorQualityComparisonCalculator
            .zeroEventGuardPassed(
                0.0, 30.0, MetricDirection.LOWER_IS_BETTER, threshold
            )).isTrue();
        assertThat(PushEvaluatorQualityComparisonCalculator
            .zeroEventGuardPassed(
                0.05, 20.0, MetricDirection.LOWER_IS_BETTER, threshold
            )).isTrue();
    }

    private CalculationHeader header(ComparisonType type) {
        return header(type, policy());
    }

    private CalculationHeader header(ComparisonType type, PolicyDraft policy) {
        UUID comparisonId = uuid(1);
        return new CalculationHeader(
            comparisonId, uuid(2), "READABILITY",
            ComparisonPurpose.APPROVAL, type,
            type == ComparisonType.PAIR ? uuid(3) : null,
            type == ComparisonType.PAIR ? sha('b') : null,
            uuid(4), sha('c'), uuid(5), 7, sha('p'),
            mapper.valueToTree(policy), 11, sha('r')
        );
    }

    private PolicyDraft policy() {
        MetricThreshold threshold = new MetricThreshold(
            MetricCode.ACCURACY, 0.60, 0.05, 0.05,
            0.10, 1.0, 1, 1
        );
        return new PolicyDraft(
            TaskType.BINARY, RiskMode.BALANCED,
            MetricCode.ACCURACY, List.of(),
            Set.of(EvidenceSource.GOLDEN, EvidenceSource.PRODUCTION),
            Map.of(
                "PASS", "POSITIVE", "WARN", "NEGATIVE",
                "REVIEW", "NEGATIVE", "BLOCK", "NEGATIVE",
                "ABSTAIN", "ABSTAINED"
            ),
            Map.of(MetricCode.ACCURACY, threshold),
            new TechnicalPolicy(
                1.0, 1.0, 0.0, 0.0, 0.0, 0.0,
                0, 0, Map.of(), false
            ),
            new StatisticalPolicy(
                0.05, 0.95, 0.80, 500, 731_992L,
                0.80, 0.20, Map.of(MetricCode.ACCURACY, 0.05)
            ),
            List.of(),
            new NumericOutcomeMapping(0.75, "NEGATIVE", "POSITIVE")
        );
    }

    private PolicyDraft f1Policy() {
        PolicyDraft base = policy();
        MetricThreshold threshold = new MetricThreshold(
            MetricCode.F1, 0.80, 0.05, 0.05,
            0.10, 0.20, 1, 1
        );
        StatisticalPolicy statistical = base.statisticalPolicy();
        return new PolicyDraft(
            base.taskType(), base.riskMode(), MetricCode.F1, List.of(),
            base.requiredSources(), base.outcomeMapping(),
            Map.of(MetricCode.F1, threshold),
            base.technicalPolicy(),
            new StatisticalPolicy(
                statistical.alpha(), statistical.confidenceLevel(),
                statistical.power(), statistical.bootstrapReplications(),
                statistical.deterministicSeed(),
                statistical.agreementAlphaLowerBound(),
                statistical.agreementMaximumCiHalfWidth(),
                Map.of(MetricCode.F1, 0.05)
            ),
            List.of(),
            base.numericOutcomeMapping()
        );
    }

    private List<EvidenceInput> evidence() {
        return List.of(
            new EvidenceInput(
                EvidenceSource.GOLDEN, uuid(10), uuid(11),
                sha('g'), sha('h'), null, "READY", 4, 4, 0, 4.0
            ),
            new EvidenceInput(
                EvidenceSource.PRODUCTION, uuid(12), uuid(13),
                sha('q'), sha('m'), sha('s'), "READY", 4, 4, 0, 4.0
            )
        );
    }

    private List<ObservationInput> observations(ComparisonType type) {
        List<ObservationInput> values = new ArrayList<>();
        for (EvidenceSource source : EvidenceSource.values()) {
            if (type == ComparisonType.PAIR) {
                values.add(observation(source, ComparisonSide.BASELINE, 0.50));
            }
            values.add(observation(source, ComparisonSide.CANDIDATE, 0.75));
        }
        return values;
    }

    private ObservationInput observation(
        EvidenceSource source,
        ComparisonSide side,
        double accuracy
    ) {
        boolean baseline = side == ComparisonSide.BASELINE;
        Map<MetricCode, MetricEstimateV2> metrics = new EnumMap<>(
            MetricCode.class
        );
        metrics.put(MetricCode.ACCURACY, ratio(
            MetricCode.ACCURACY, MetricDirection.HIGHER_IS_BETTER,
            accuracy, accuracy * 4, 4, 0.50, 0.95
        ));
        metrics.put(MetricCode.RECALL, ratio(
            MetricCode.RECALL, MetricDirection.HIGHER_IS_BETTER,
            accuracy, accuracy * 2, 2, 0.40, 1.0
        ));
        metrics.put(MetricCode.SPECIFICITY, ratio(
            MetricCode.SPECIFICITY, MetricDirection.HIGHER_IS_BETTER,
            accuracy, accuracy * 2, 2, 0.40, 1.0
        ));
        metrics.put(MetricCode.COVERAGE, ratio(
            MetricCode.COVERAGE, MetricDirection.HIGHER_IS_BETTER,
            1.0, 4, 4, 0.90, 1.0
        ));
        metrics.put(MetricCode.DECISION_COVERAGE, ratio(
            MetricCode.DECISION_COVERAGE,
            MetricDirection.HIGHER_IS_BETTER, 1.0, 4, 4, 0.90, 1.0
        ));
        metrics.put(MetricCode.ABSTAIN_RATE, ratio(
            MetricCode.ABSTAIN_RATE, MetricDirection.LOWER_IS_BETTER,
            0.0, 0, 4, 0.0, 0.10
        ));
        metrics.put(MetricCode.ERROR_RATE, ratio(
            MetricCode.ERROR_RATE, MetricDirection.LOWER_IS_BETTER,
            0.0, 0, 4, 0.0, 0.10
        ));
        metrics.put(MetricCode.MISSING_RATE, ratio(
            MetricCode.MISSING_RATE, MetricDirection.LOWER_IS_BETTER,
            0.0, 0, 4, 0.0, 0.10
        ));
        metrics.put(MetricCode.F1, f1(source, baseline));
        if (source == EvidenceSource.PRODUCTION) {
            metrics.put(MetricCode.KRIPPENDORFF_ALPHA, ratio(
                MetricCode.KRIPPENDORFF_ALPHA,
                MetricDirection.HIGHER_IS_BETTER,
                0.95, 0.95, 4, 0.85, 1.0
            ));
        }
        long seed = source == EvidenceSource.GOLDEN ? 20 : 30;
        return new ObservationInput(
            source, side, uuid(seed + (baseline ? 1 : 2)),
            uuid(seed + (baseline ? 3 : 4)),
            baseline ? uuid(3) : uuid(4),
            baseline ? sha('b') : sha('c'),
            source == EvidenceSource.GOLDEN ? uuid(10) : uuid(12),
            source == EvidenceSource.GOLDEN ? uuid(11) : uuid(13),
            source == EvidenceSource.GOLDEN ? sha('g') : sha('q'),
            source == EvidenceSource.GOLDEN ? sha('h') : sha('m'),
            source == EvidenceSource.PRODUCTION ? sha('s') : null,
            sha(baseline ? 'x' : 'y'), "HEALTHY",
            4, 4, 4, 0, 0, 0,
            PushEvaluatorQualityObservationProjector.PROJECTOR_VERSION,
            PushEvaluatorQualityObservationProjector.CALCULATOR_VERSION,
            PushEvaluatorQualityObservationProjector
                .STATISTICAL_METHOD_VERSION,
            PushEvaluatorQualityObservationProjector.RNG_ALGORITHM_VERSION,
            CostAttributionStatus.EXACT, metrics
        );
    }

    private MetricEstimateV2 f1(
        EvidenceSource source,
        boolean baseline
    ) {
        List<PushEvaluatorQualityStatistics.BinaryObservation> rows = List.of(
            binaryObservation(
                "1", true, PredictedClass.POSITIVE, "campaign-1"
            ),
            binaryObservation(
                "2", true,
                baseline ? PredictedClass.NEGATIVE : PredictedClass.POSITIVE,
                "campaign-2"
            ),
            binaryObservation(
                "3", false,
                baseline ? PredictedClass.POSITIVE : PredictedClass.NEGATIVE,
                "campaign-1"
            ),
            binaryObservation(
                "4", false, PredictedClass.NEGATIVE, "campaign-2"
            )
        );
        Map<MetricCode, MetricEstimateV2> estimates =
            source == EvidenceSource.PRODUCTION
                ? statistics.weightedBinaryMetrics(
                    rows, 0.95, 500, 731_992L, sha('9'), 1.0
                )
                : statistics.unweightedBinaryMetrics(
                    rows, 0.95, 500, 731_992L, 1.0
                );
        return estimates.get(MetricCode.F1);
    }

    private static PushEvaluatorQualityStatistics.BinaryObservation
    binaryObservation(
        String itemKey,
        boolean oraclePositive,
        PredictedClass prediction,
        String clusterId
    ) {
        return new PushEvaluatorQualityStatistics.BinaryObservation(
            itemKey, oraclePositive, prediction, 1.0, "ALL", clusterId
        );
    }

    private MetricEstimateV2 ratio(
        MetricCode code,
        MetricDirection direction,
        double value,
        double numerator,
        double denominator,
        double lower,
        double upper
    ) {
        return MetricEstimateV2.defined(
            code, direction, value, numerator, denominator, 4, 0.95,
            new ConfidenceInterval(lower, upper, "TEST_INTERVAL")
        );
    }

    private List<PairedEvidenceItem> items(
        ComparisonType type,
        boolean completeProbability
    ) throws Exception {
        List<PairedEvidenceItem> values = new ArrayList<>();
        for (EvidenceSource source : EvidenceSource.values()) {
            for (int index = 0; index < 4; index++) {
                boolean positive = index < 2;
                String expected = positive ? "PASS" : "BLOCK";
                String baseline = switch (index) {
                    case 0 -> "PASS";
                    case 1, 2 -> "BLOCK";
                    default -> "PASS";
                };
                String candidate = switch (index) {
                    case 0, 1 -> "PASS";
                    default -> "BLOCK";
                };
                values.add(new PairedEvidenceItem(
                    source,
                    source == EvidenceSource.GOLDEN ? uuid(11) : uuid(13),
                    uuid(100 + source.ordinal() * 10 + index),
                    mapper.readTree(("""
                        {"evaluatorExpectations":{"READABILITY":{"decision":"%s"}}}
                        """).formatted(expected)),
                    type == ComparisonType.PAIR ? "COMPLETED" : null,
                    type == ComparisonType.PAIR
                        ? prediction(baseline) : null,
                    null, "COMPLETED", prediction(candidate), null,
                    "S" + index % 2, "unit-" + index,
                    "campaign-" + index / 2, 1,
                    inclusionProbability(
                        source, completeProbability, index
                    )
                ));
            }
        }
        return values;
    }

    private JsonNode prediction(String decision) throws Exception {
        return mapper.readTree(("""
            {"READABILITY":{"decision":"ABSTAIN","score":%s,"findingCodes":[]}}
            """).formatted("PASS".equals(decision) ? "1.0" : "0.0"));
    }

    private static Double inclusionProbability(
        EvidenceSource source,
        boolean complete,
        int index
    ) {
        if (source != EvidenceSource.PRODUCTION) return 1.0;
        return complete || index > 0 ? 1.0 : null;
    }

    private static String sha(char value) {
        return Character.toString(value).repeat(64);
    }

    private static UUID uuid(long value) {
        return new UUID(0, value);
    }

    private static class NoopPort
        implements PushEvaluatorQualityCalculationPort {

        @Override
        public Mono<CalculationHeader> findNextReady(
            String projectorVersion,
            String calculatorVersion
        ) {
            return Mono.empty();
        }

        @Override
        public Flux<EvidenceInput> loadEvidence(UUID comparisonId) {
            return Flux.empty();
        }

        @Override
        public Flux<ObservationInput> loadObservations(
            UUID comparisonId,
            String projectorVersion,
            String calculatorVersion
        ) {
            return Flux.empty();
        }

        @Override
        public Flux<PairedEvidenceItem> loadItems(
            UUID comparisonId,
            ComparisonType comparisonType,
            String projectorVersion,
            String calculatorVersion
        ) {
            return Flux.empty();
        }

        @Override
        public Mono<Boolean> store(
            CalculatedComparison value,
            Instant now
        ) {
            return Mono.just(false);
        }

        @Override
        public Mono<Boolean> fail(
            UUID comparisonId,
            long expectedAggregateRevision,
            String failureCode,
            Instant now
        ) {
            return Mono.just(false);
        }
    }
}
