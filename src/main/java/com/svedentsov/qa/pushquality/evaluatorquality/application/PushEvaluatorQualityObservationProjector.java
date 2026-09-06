package com.svedentsov.qa.pushquality.evaluatorquality.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ClaimedEvent;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ObservationProjection;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ProjectionContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.RawItem;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.ReviewerVote;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.UsageAttempt;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityProjectionPort.UsageFact;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.BinaryObservation;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.ConfusionMatrix;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityStatistics.PredictedClass;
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
    .PushEvaluatorQualityContracts.MetricStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** Fenced terminal-run projector for immutable approval-grade observations. */
@Component
@ConditionalOnProperty(
    prefix = "app.pushquality.evaluator-quality",
    name = "commands-enabled",
    havingValue = "true"
)
public final class PushEvaluatorQualityObservationProjector {

    static final String PROJECTOR_VERSION =
        "push-evaluator-quality-observation-projector-v2";
    static final String CALCULATOR_VERSION =
        "push-evaluator-quality-binary-calculator-v4";
    static final String STATISTICAL_METHOD_VERSION =
        "push-evaluator-quality-statistics-v3";
    static final String RNG_ALGORITHM_VERSION =
        "java.util.SplittableRandom-v1";

    private static final Logger LOGGER = LoggerFactory.getLogger(
        PushEvaluatorQualityObservationProjector.class
    );
    private static final Duration LEASE = Duration.ofMinutes(5);
    private static final int MAX_ACTIONS_PER_POLL = 64;
    private static final BigDecimal TOKENS_PER_RATE_UNIT =
        BigDecimal.valueOf(1_000_000L);
    private static final List<MetricCode> BINARY_METRICS = List.of(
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
        MetricCode.F1
    );

    private final PushEvaluatorQualityProjectionPort projection;
    private final PushEvaluatorQualityStatistics statistics;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final Clock clock;
    private final String workerId;
    private final AtomicBoolean polling = new AtomicBoolean();

    @Autowired
    public PushEvaluatorQualityObservationProjector(
        PushEvaluatorQualityProjectionPort projection,
        ObjectMapper mapper
    ) {
        this(
            projection,
            new PushEvaluatorQualityStatistics(),
            new PushEvaluatorQualityCanonicalizer(mapper),
            Clock.systemUTC(),
            "push-evaluator-quality-projector-" + UUID.randomUUID()
        );
    }

    PushEvaluatorQualityObservationProjector(
        PushEvaluatorQualityProjectionPort projection,
        PushEvaluatorQualityStatistics statistics,
        PushEvaluatorQualityCanonicalizer canonicalizer,
        Clock clock,
        String workerId
    ) {
        this.projection = Objects.requireNonNull(projection, "projection");
        this.statistics = Objects.requireNonNull(statistics, "statistics");
        this.canonicalizer = Objects.requireNonNull(
            canonicalizer, "canonicalizer"
        );
        this.clock = Objects.requireNonNull(clock, "clock");
        this.workerId = requireWorker(workerId);
    }

    @Scheduled(
        fixedDelayString = "${app.pushquality.evaluator-quality.projector-poll-delay:PT2S}",
        initialDelayString = "${app.pushquality.evaluator-quality.projector-initial-delay:PT5S}"
    )
    Mono<Void> poll() {
        return Mono.defer(() -> {
            if (!polling.compareAndSet(false, true)) return Mono.empty();
            return processAvailable()
                .doOnError(error -> LOGGER.warn(
                    "Evaluator quality observation projector poll failed", error
                ))
                .onErrorResume(ignored -> Mono.empty())
                .doFinally(ignored -> polling.set(false));
        });
    }

    public Mono<Void> processAvailable() {
        return drain(MAX_ACTIONS_PER_POLL);
    }

    public Mono<Boolean> processOne() {
        Instant now = clock.instant();
        return projection.claimNext(workerId, now, now.plus(LEASE))
            .flatMap(event -> process(event).thenReturn(true))
            .defaultIfEmpty(false);
    }

    private Mono<Void> drain(int remaining) {
        if (remaining <= 0) return Mono.empty();
        return processOne().flatMap(processed -> processed
            ? drain(remaining - 1)
            : Mono.empty());
    }

    private Mono<Void> process(ClaimedEvent event) {
        return projection.loadContext(event)
            .switchIfEmpty(Mono.error(failure("PROJECTION_CONTEXT_NOT_FOUND")))
            .flatMap(context -> {
                if (!context.comparisonRun()) {
                    return projection.deliverIgnored(
                        event, workerId, clock.instant()
                    );
                }
                validateContext(context);
                return Mono.zip(
                        projection.loadItems(context).collectList(),
                        projection.loadUsage(context).collectList(),
                        projection.loadReviewerVotes(context).collectList()
                    )
                    .map(data -> project(
                        context, data.getT1(), data.getT2(), data.getT3()
                    ))
                    .flatMap(value -> projection.storeAndDeliver(
                        value, workerId, clock.instant()
                    ))
                    .then();
            })
            .onErrorResume(error -> fail(event, error));
    }

    private Mono<Void> fail(ClaimedEvent event, Throwable error) {
        String code = error instanceof ProjectionFailure typed
            ? typed.code : "OBSERVATION_PROJECTION_FAILED";
        Instant now = clock.instant();
        long seconds = Math.min(300L, 1L << Math.min(event.attempts(), 8));
        LOGGER.warn(
            "Evaluator quality observation projection failed event_id={} code={}",
            event.id(), code, error
        );
        return projection.fail(
                event, workerId, code, now, now.plusSeconds(seconds)
            )
            .onErrorResume(fenceError -> {
                LOGGER.warn(
                    "Evaluator quality projector could not persist failure event_id={}",
                    event.id(), fenceError
                );
                return Mono.empty();
            });
    }

    private static void validateContext(ProjectionContext context) {
        if (context.slotId() == null) {
            throw failure("COMPARISON_SLOT_NOT_BOUND");
        }
        if (!"COMPLETED".equals(context.runStatus())) {
            throw failure("COMPARISON_RUN_NOT_COMPLETED");
        }
        if (!context.exactBinding()) {
            throw failure("EXACT_EVALUATOR_BINDING_MISSING");
        }
        if (context.comparisonId() == null || context.projectId() == null
            || context.evaluatorCode() == null || context.source() == null
            || context.side() == null || context.evaluatorVersionId() == null
            || context.evaluatorVersionNumber() <= 0
            || context.runCompletedAt() == null
            || !sha256(context.artifactDigest())
            || !sha256(context.populationFingerprint())
            || !sha256(context.manifestDigest())
            || context.policy() == null) {
            throw failure("COMPARISON_EVIDENCE_LINEAGE_INCOMPLETE");
        }
        if (context.source() == EvidenceSource.PRODUCTION
            && (context.annotationBatchId() == null
                || !sha256(context.samplingDesignDigest()))) {
            throw failure("PRODUCTION_ANNOTATION_EVIDENCE_MISSING");
        }
    }

    private ObservationProjection project(
        ProjectionContext context,
        List<RawItem> items,
        List<UsageAttempt> attempts,
        List<ReviewerVote> reviewerVotes
    ) {
        Policy policy = policy(context.policy());
        ItemProjection itemProjection = observations(context, items, policy);
        ConfusionMatrix matrix = statistics.confusionMatrix(
            itemProjection.observations
        );

        List<MetricEstimateV2> metrics = new ArrayList<>();
        metrics.add(count(
            MetricCode.TRUE_POSITIVES, matrix.truePositive(), matrix.eligible()
        ));
        metrics.add(count(
            MetricCode.FALSE_POSITIVES, matrix.falsePositive(), matrix.eligible()
        ));
        metrics.add(count(
            MetricCode.TRUE_NEGATIVES, matrix.trueNegative(), matrix.eligible()
        ));
        metrics.add(count(
            MetricCode.FALSE_NEGATIVES, matrix.falseNegative(), matrix.eligible()
        ));
        metrics.add(count(
            MetricCode.ABSTAINED, matrix.abstained(), matrix.eligible()
        ));

        Map<MetricCode, MetricEstimateV2> quality;
        if (context.source() == EvidenceSource.PRODUCTION) {
            quality = itemProjection.invalidSamplingWeight
                ? unavailableWeightedMetrics(
                    matrix.eligible(), policy.confidenceLevel,
                    context.samplingDesignDigest()
                )
                : statistics.weightedBinaryMetrics(
                    itemProjection.observations,
                    policy.confidenceLevel,
                    policy.bootstrapReplications,
                    policy.deterministicSeed,
                    context.samplingDesignDigest(),
                    policy.fBeta
                );
        } else {
            quality = statistics.unweightedBinaryMetrics(
                itemProjection.observations,
                policy.confidenceLevel,
                policy.bootstrapReplications,
                policy.deterministicSeed,
                policy.fBeta
            );
        }
        metrics.addAll(quality.values());
        MetricEstimateV2 accuracy = quality.get(MetricCode.ACCURACY);
        metrics.add(copyMetric(MetricCode.AGREEMENT, accuracy));
        if (context.source() == EvidenceSource.PRODUCTION) {
            metrics.add(copyMetric(MetricCode.MANUAL_AGREEMENT, accuracy));
            metrics.add(reliability(
                reviewerVotes, policy.confidenceLevel,
                policy.bootstrapReplications, policy.deterministicSeed
            ));
        }

        UsageProjection usage = usage(
            attempts, context.evaluatorVersionId(), policy.confidenceLevel
        );
        metrics.addAll(usage.metrics);
        metrics.sort(Comparator.comparing(value -> value.metric().name()));

        String technicalStatus = technicalStatus(
            context, policy, matrix, quality, usage,
            itemProjection.invalidSamplingWeight
        );
        String sliceFingerprint = canonicalizer.sha256(Map.of(
            "source", context.source(),
            "datasetId", context.datasetId(),
            "datasetRevisionId", context.datasetRevisionId(),
            "populationFingerprint", context.populationFingerprint(),
            "manifestDigest", context.manifestDigest(),
            "samplingDesignDigest", Objects.toString(
                context.samplingDesignDigest(), ""
            )
        ));
        Map<String, Object> config = new LinkedHashMap<>();
        config.put("requestedProfilePublicationId",
            context.requestedProfilePublicationId());
        config.put("actualProfilePublicationId",
            context.actualProfilePublicationId());
        config.put("executionPlanDigest", context.executionPlanDigest());
        config.put("evaluatorVersionId", context.evaluatorVersionId());
        config.put("evaluatorVersionNumber", context.evaluatorVersionNumber());
        config.put("artifactDigest", context.artifactDigest());
        config.put("fBeta", policy.fBeta());
        config.put("policyDigest", canonicalizer.sha256(context.policy()));
        String configFingerprint = canonicalizer.sha256(config);

        List<Map<String, Object>> itemEvidence = itemProjection.observations
            .stream()
            .map(value -> Map.<String, Object>of(
                "itemKey", value.itemKey(),
                "oraclePositive", value.oraclePositive(),
                "prediction", value.prediction(),
                "weight", value.weight(),
                "stratum", value.stratum(),
                "clusterId", value.clusterId()
            ))
            .toList();
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("canonicalizerVersion",
            PushEvaluatorQualityCanonicalizer.VERSION);
        evidence.put("runId", context.event().runId());
        evidence.put("runRevision", context.event().runRevision());
        evidence.put("eventFingerprint", context.event().eventFingerprint());
        evidence.put("comparisonId", context.comparisonId());
        evidence.put("slotId", context.slotId());
        evidence.put("side", context.side());
        evidence.put("sliceFingerprint", sliceFingerprint);
        evidence.put("configFingerprint", configFingerprint);
        evidence.put("items", itemEvidence);
        evidence.put("metrics", metrics);
        evidence.put("usageFacts", usage.facts);
        String evidenceDigest = canonicalizer.sha256(evidence);
        UUID observationId = deterministicId(
            "push-evaluator-quality-observation-v1:"
                + context.event().runId() + ":" + context.evaluatorVersionId()
                + ":" + PROJECTOR_VERSION + ":" + CALCULATOR_VERSION
        );

        return new ObservationProjection(
            observationId,
            context,
            evidenceDigest,
            sliceFingerprint,
            configFingerprint,
            technicalStatus,
            matrix.eligible(),
            matrix.evaluated(),
            matrix.decided(),
            matrix.missing(),
            matrix.errors(),
            matrix.abstained(),
            metrics,
            usage.facts,
            PROJECTOR_VERSION,
            CALCULATOR_VERSION,
            STATISTICAL_METHOD_VERSION,
            RNG_ALGORITHM_VERSION,
            Objects.requireNonNull(context.runCompletedAt(), "runCompletedAt")
        );
    }

    private static ItemProjection observations(
        ProjectionContext context,
        List<RawItem> items,
        Policy policy
    ) {
        List<BinaryObservation> observations = new ArrayList<>();
        boolean invalidWeight = false;
        Set<UUID> seen = new LinkedHashSet<>();
        for (RawItem item : items) {
            if (!seen.add(item.revisionItemId())) {
                throw failure("DUPLICATE_RUN_ITEM_LINEAGE");
            }
            JsonNode expectation = item.oracleSnapshot()
                .path("evaluatorExpectations")
                .path(context.evaluatorCode());
            if (expectation.isMissingNode() || expectation.isNull()) continue;
            String expectedDecision = text(expectation, "decision");
            OutcomeClass expected = policy.outcome(expectedDecision);
            if (expected == OutcomeClass.ABSTAINED) continue;

            PredictedClass prediction;
            if ("FAILED".equals(item.status()) || item.errorCode() != null) {
                prediction = PredictedClass.ERROR;
            } else {
                JsonNode evaluatorPrediction = item.prediction() == null
                    ? null : item.prediction().path(context.evaluatorCode());
                if (evaluatorPrediction == null
                    || evaluatorPrediction.isMissingNode()
                    || evaluatorPrediction.isNull()
                    || evaluatorPrediction.path("decision").isMissingNode()) {
                    prediction = PredictedClass.MISSING;
                } else {
                    prediction = switch (policy.prediction(evaluatorPrediction)) {
                        case POSITIVE -> PredictedClass.POSITIVE;
                        case NEGATIVE -> PredictedClass.NEGATIVE;
                        case ABSTAINED -> PredictedClass.ABSTAIN;
                    };
                }
            }
            double weight = 1.0;
            if (context.source() == EvidenceSource.PRODUCTION) {
                Double probability = item.inclusionProbability();
                if (probability == null || !Double.isFinite(probability)
                    || probability <= 0 || probability > 1) {
                    invalidWeight = true;
                } else {
                    weight = 1.0 / probability;
                }
            }
            observations.add(new BinaryObservation(
                item.revisionItemId().toString(),
                expected == OutcomeClass.POSITIVE,
                prediction,
                weight,
                item.stratum(),
                item.clusterId()
            ));
        }
        return new ItemProjection(List.copyOf(observations), invalidWeight);
    }

    private static UsageProjection usage(
        List<UsageAttempt> attempts,
        UUID evaluatorVersionId,
        double confidenceLevel
    ) {
        List<UsageFact> facts = new ArrayList<>();
        if (attempts.isEmpty()) {
            return new UsageProjection(
                List.of(),
                unavailableUsageMetrics(
                    confidenceLevel, 0, "NO_ATTRIBUTABLE_ATTEMPTS"
                ),
                CostAttributionStatus.UNAVAILABLE
            );
        }

        List<Long> latencies = new ArrayList<>();
        BigDecimal inputTokens = BigDecimal.ZERO;
        BigDecimal outputTokens = BigDecimal.ZERO;
        BigDecimal attributedCost = BigDecimal.ZERO;
        int exact = 0;
        int allocated = 0;
        int partial = 0;
        int notConfigured = 0;
        int unavailable = 0;
        Set<String> currencies = new LinkedHashSet<>();
        Set<UUID> seenAttempts = new LinkedHashSet<>();
        boolean telemetryComplete = true;

        for (UsageAttempt attempt : attempts.stream()
            .sorted(Comparator.comparing(UsageAttempt::startedAt)
                .thenComparing(UsageAttempt::attemptId))
            .toList()) {
            if (!evaluatorVersionId.equals(attempt.evaluatorVersionId())) {
                throw failure("USAGE_EVALUATOR_VERSION_MISMATCH");
            }
            if (!seenAttempts.add(attempt.attemptId())) {
                throw failure("DUPLICATE_USAGE_ATTRIBUTION");
            }

            CostAttributionStatus status = attempt.attributionStatus();
            BigDecimal cost = null;
            BigDecimal fraction = attempt.allocationFraction();
            Long factInputTokens = null;
            Long factOutputTokens = null;
            Long factLatencyMs = null;
            boolean verifiedModel = attempt.modelVerified();
            boolean verifiedRateCard = attempt.rateCardVerified()
                && attempt.rateCardVersionId() != null
                && attempt.inputTokenRate() != null
                && attempt.outputTokenRate() != null;

            if (!verifiedModel) {
                status = CostAttributionStatus.UNAVAILABLE;
            } else if ((status == CostAttributionStatus.EXACT
                || status == CostAttributionStatus.ALLOCATED)
                && !verifiedRateCard) {
                status = CostAttributionStatus.UNAVAILABLE;
            }

            switch (status) {
                case EXACT, ALLOCATED -> {
                    BigDecimal appliedFraction = status
                        == CostAttributionStatus.EXACT
                        ? BigDecimal.ONE : fraction;
                    factInputTokens = (long) attempt.inputTokens();
                    factOutputTokens = (long) attempt.outputTokens();
                    factLatencyMs = attempt.latencyMs();
                    latencies.add(attempt.latencyMs());
                    inputTokens = inputTokens.add(
                        BigDecimal.valueOf(attempt.inputTokens())
                            .multiply(appliedFraction)
                    );
                    outputTokens = outputTokens.add(
                        BigDecimal.valueOf(attempt.outputTokens())
                            .multiply(appliedFraction)
                    );
                    cost = BigDecimal.valueOf(attempt.inputTokens())
                        .multiply(attempt.inputTokenRate())
                        .add(BigDecimal.valueOf(attempt.outputTokens())
                            .multiply(attempt.outputTokenRate()))
                        .multiply(appliedFraction)
                        .divide(
                            TOKENS_PER_RATE_UNIT, 12,
                            RoundingMode.HALF_EVEN
                        );
                    attributedCost = attributedCost.add(cost);
                    currencies.add(attempt.currency());
                    if (status == CostAttributionStatus.EXACT) exact++;
                    else allocated++;
                }
                case NOT_CONFIGURED -> {
                    BigDecimal appliedFraction = fraction == null
                        ? BigDecimal.ONE : fraction;
                    factInputTokens = (long) attempt.inputTokens();
                    factOutputTokens = (long) attempt.outputTokens();
                    factLatencyMs = attempt.latencyMs();
                    latencies.add(attempt.latencyMs());
                    inputTokens = inputTokens.add(
                        BigDecimal.valueOf(attempt.inputTokens())
                            .multiply(appliedFraction)
                    );
                    outputTokens = outputTokens.add(
                        BigDecimal.valueOf(attempt.outputTokens())
                            .multiply(appliedFraction)
                    );
                    notConfigured++;
                }
                case PARTIAL -> {
                    partial++;
                    telemetryComplete = false;
                    if (fraction != null) {
                        factInputTokens = (long) attempt.inputTokens();
                        factOutputTokens = (long) attempt.outputTokens();
                        factLatencyMs = attempt.latencyMs();
                    }
                }
                case UNAVAILABLE -> {
                    unavailable++;
                    telemetryComplete = false;
                }
            }
            facts.add(new UsageFact(
                deterministicId(
                    "push-evaluator-quality-usage-v2:" + attempt.attemptId()
                        + ":" + evaluatorVersionId
                ),
                attempt.attemptId(),
                status,
                attempt.rateCardVersionId(),
                attempt.allocationMethod(),
                fraction,
                factInputTokens,
                factOutputTokens,
                null,
                null,
                factLatencyMs,
                cost,
                attempt.provider(),
                attempt.model(),
                attempt.currency()
            ));
        }

        int attributed = exact + allocated;
        CostAttributionStatus aggregate;
        if (partial > 0
            || unavailable > 0 && unavailable < attempts.size()
            || attributed > 0 && notConfigured > 0
            || currencies.size() > 1) {
            aggregate = CostAttributionStatus.PARTIAL;
        } else if (unavailable == attempts.size()) {
            aggregate = CostAttributionStatus.UNAVAILABLE;
        } else if (notConfigured == attempts.size()) {
            aggregate = CostAttributionStatus.NOT_CONFIGURED;
        } else if (attributed == attempts.size()) {
            aggregate = allocated > 0
                ? CostAttributionStatus.ALLOCATED
                : CostAttributionStatus.EXACT;
        } else {
            aggregate = CostAttributionStatus.PARTIAL;
        }

        if (!telemetryComplete) {
            return new UsageProjection(
                List.copyOf(facts),
                unavailableUsageMetrics(
                    confidenceLevel, attempts.size(),
                    aggregate == CostAttributionStatus.PARTIAL
                        ? "PARTIAL_USAGE_ATTRIBUTION"
                        : "USAGE_ATTRIBUTION_UNAVAILABLE"
                ),
                aggregate
            );
        }

        List<MetricEstimateV2> metrics = new ArrayList<>();
        latencies.sort(Long::compareTo);
        metrics.add(measurement(
            MetricCode.LATENCY_P50_MS, percentile(latencies, 0.50),
            attempts.size(), confidenceLevel
        ));
        metrics.add(measurement(
            MetricCode.LATENCY_P95_MS, percentile(latencies, 0.95),
            attempts.size(), confidenceLevel
        ));
        metrics.add(measurement(
            MetricCode.LATENCY_P99_MS, percentile(latencies, 0.99),
            attempts.size(), confidenceLevel
        ));
        metrics.add(measurement(
            MetricCode.LATENCY_TOTAL_MS,
            latencies.stream().mapToLong(Long::longValue).sum(),
            attempts.size(), confidenceLevel
        ));
        metrics.add(measurement(
            MetricCode.INPUT_TOKENS, inputTokens.doubleValue(),
            attempts.size(), confidenceLevel
        ));
        metrics.add(measurement(
            MetricCode.OUTPUT_TOKENS, outputTokens.doubleValue(),
            attempts.size(), confidenceLevel
        ));
        metrics.add(unavailable(
            MetricCode.CACHED_TOKENS,
            MetricDirection.LOWER_IS_BETTER,
            attempts.size(), confidenceLevel,
            "PROVIDER_TELEMETRY_NOT_EXPOSED"
        ));
        metrics.add(unavailable(
            MetricCode.REASONING_TOKENS,
            MetricDirection.LOWER_IS_BETTER,
            attempts.size(), confidenceLevel,
            "PROVIDER_TELEMETRY_NOT_EXPOSED"
        ));
        metrics.add(measurement(
            MetricCode.TOTAL_TOKENS,
            inputTokens.add(outputTokens).doubleValue(),
            attempts.size(), confidenceLevel
        ));

        MetricEstimateV2 costMetric;
        if (aggregate == CostAttributionStatus.EXACT
            || aggregate == CostAttributionStatus.ALLOCATED) {
            costMetric = measurement(
                MetricCode.COST, attributedCost.doubleValue(),
                attempts.size(), confidenceLevel
            );
        } else if (aggregate == CostAttributionStatus.NOT_CONFIGURED) {
            costMetric = unavailable(
                MetricCode.COST, MetricDirection.LOWER_IS_BETTER,
                attempts.size(), confidenceLevel,
                "RATE_CARD_NOT_CONFIGURED"
            );
        } else {
            costMetric = unavailable(
                MetricCode.COST, MetricDirection.LOWER_IS_BETTER,
                attempts.size(), confidenceLevel,
                currencies.size() > 1
                    ? "MIXED_CURRENCY"
                    : "PARTIAL_COST_ATTRIBUTION"
            );
        }
        metrics.add(costMetric);
        return new UsageProjection(
            List.copyOf(facts), List.copyOf(metrics), aggregate
        );
    }

    private static List<MetricEstimateV2> unavailableUsageMetrics(
        double confidenceLevel,
        int sampleSize,
        String reasonCode
    ) {
        List<MetricEstimateV2> result = new ArrayList<>();
        for (MetricCode metric : List.of(
            MetricCode.LATENCY_P50_MS,
            MetricCode.LATENCY_P95_MS,
            MetricCode.LATENCY_P99_MS,
            MetricCode.LATENCY_TOTAL_MS,
            MetricCode.INPUT_TOKENS,
            MetricCode.OUTPUT_TOKENS,
            MetricCode.CACHED_TOKENS,
            MetricCode.REASONING_TOKENS,
            MetricCode.TOTAL_TOKENS,
            MetricCode.COST
        )) {
            result.add(unavailable(
                metric, MetricDirection.LOWER_IS_BETTER,
                sampleSize, confidenceLevel, reasonCode
            ));
        }
        return result;
    }

    private MetricEstimateV2 reliability(
        List<ReviewerVote> votes,
        double confidenceLevel,
        int replications,
        long seed
    ) {
        Map<UUID, List<String>> byUnit = new LinkedHashMap<>();
        votes.forEach(vote -> byUnit.computeIfAbsent(
            vote.unitId(), ignored -> new ArrayList<>()
        ).add(vote.label()));
        var estimate = statistics.krippendorffNominal(
            byUnit.values().stream().map(List::copyOf).toList(),
            replications,
            confidenceLevel,
            seed
        );
        return new MetricEstimateV2(
            MetricCode.KRIPPENDORFF_ALPHA,
            MetricDirection.HIGHER_IS_BETTER,
            estimate.status(),
            estimate.alpha(),
            estimate.alpha(),
            (double) estimate.unitCount(),
            estimate.unitCount(),
            null,
            confidenceLevel,
            estimate.confidenceInterval(),
            false,
            null,
            estimate.confidenceInterval().method(),
            null,
            estimate.reasonCode()
        );
    }

    private static String technicalStatus(
        ProjectionContext context,
        Policy policy,
        ConfusionMatrix matrix,
        Map<MetricCode, MetricEstimateV2> quality,
        UsageProjection usage,
        boolean invalidSamplingWeight
    ) {
        if (invalidSamplingWeight
            || (context.source() == EvidenceSource.PRODUCTION
                && (!"READY".equals(context.labelStatus())
                    || context.remainingCount() > 0))
            || policy.costGateRequired
                && usage.costStatus != CostAttributionStatus.EXACT
                && usage.costStatus != CostAttributionStatus.ALLOCATED) {
            return "INSUFFICIENT_EVIDENCE";
        }
        double coverage = value(quality, MetricCode.COVERAGE);
        double decisionCoverage = value(
            quality, MetricCode.DECISION_COVERAGE
        );
        double abstainRate = value(quality, MetricCode.ABSTAIN_RATE);
        double coverageFloor = context.source() == EvidenceSource.GOLDEN
            ? 1.0 : policy.coverageFloor;
        if (!Double.isFinite(coverage)
            || !Double.isFinite(decisionCoverage)
            || !Double.isFinite(abstainRate)) {
            return "INSUFFICIENT_EVIDENCE";
        }
        if (coverage < coverageFloor
            || decisionCoverage < policy.decisionCoverageFloor
            || abstainRate > policy.abstainRateCeiling
            || matrix.missing() > policy.unexpectedMissingCeiling
            || matrix.errors() > policy.unexpectedErrorCeiling) {
            return "TECHNICAL_BLOCKED";
        }
        Map<MetricCode, MetricEstimateV2> all = new LinkedHashMap<>(quality);
        usage.metrics.forEach(metric -> all.put(metric.metric(), metric));
        for (Map.Entry<MetricCode, Double> slo : policy.hardSlos.entrySet()) {
            MetricEstimateV2 actual = all.get(slo.getKey());
            if (actual == null || actual.status() != MetricStatus.DEFINED) {
                return "INSUFFICIENT_EVIDENCE";
            }
            boolean violated = actual.direction()
                == MetricDirection.LOWER_IS_BETTER
                ? actual.value() > slo.getValue()
                : actual.value() < slo.getValue();
            if (violated) return "TECHNICAL_BLOCKED";
        }
        return "HEALTHY";
    }

    private static Map<MetricCode, MetricEstimateV2>
    unavailableWeightedMetrics(
        int sampleSize,
        double confidenceLevel,
        String samplingDesignDigest
    ) {
        Map<MetricCode, MetricEstimateV2> result = new LinkedHashMap<>();
        for (MetricCode metric : BINARY_METRICS) {
            result.put(metric, new MetricEstimateV2(
                metric,
                direction(metric),
                MetricStatus.UNAVAILABLE,
                null,
                null,
                null,
                sampleSize,
                null,
                confidenceLevel,
                ConfidenceInterval.unavailable(
                    "STRATIFIED_PSU_PERCENTILE_BOOTSTRAP"
                ),
                true,
                "INVERSE_PROBABILITY_HAJEK",
                "STRATIFIED_PSU_PERCENTILE_BOOTSTRAP_V1",
                samplingDesignDigest,
                "MISSING_OR_INVALID_INCLUSION_PROBABILITY"
            ));
        }
        return Map.copyOf(result);
    }

    private static MetricEstimateV2 count(
        MetricCode metric,
        int count,
        int eligible
    ) {
        return new MetricEstimateV2(
            metric,
            MetricDirection.HIGHER_IS_BETTER,
            MetricStatus.DEFINED,
            (double) count,
            (double) count,
            (double) eligible,
            eligible,
            null,
            0.95,
            ConfidenceInterval.unavailable("NOT_APPLICABLE"),
            false,
            null,
            "NOT_APPLICABLE",
            null,
            null
        );
    }

    private static MetricEstimateV2 measurement(
        MetricCode metric,
        double value,
        int sampleSize,
        double confidenceLevel
    ) {
        return new MetricEstimateV2(
            metric,
            MetricDirection.LOWER_IS_BETTER,
            MetricStatus.DEFINED,
            value,
            value,
            (double) sampleSize,
            sampleSize,
            null,
            confidenceLevel,
            ConfidenceInterval.unavailable("NOT_APPLICABLE"),
            false,
            null,
            "NOT_APPLICABLE",
            null,
            null
        );
    }

    private static MetricEstimateV2 unavailable(
        MetricCode metric,
        MetricDirection direction,
        int sampleSize,
        double confidenceLevel,
        String reasonCode
    ) {
        return MetricEstimateV2.unavailable(
            metric,
            direction,
            MetricStatus.UNAVAILABLE,
            null,
            null,
            sampleSize,
            confidenceLevel,
            reasonCode
        );
    }

    private static MetricEstimateV2 copyMetric(
        MetricCode metric,
        MetricEstimateV2 source
    ) {
        return new MetricEstimateV2(
            metric,
            MetricDirection.HIGHER_IS_BETTER,
            source.status(),
            source.value(),
            source.numerator(),
            source.denominator(),
            source.sampleSize(),
            source.effectiveSampleSize(),
            source.confidenceLevel(),
            source.confidenceInterval(),
            source.weighted(),
            source.weightMethod(),
            source.varianceMethod(),
            source.samplingDesignDigest(),
            source.reasonCode()
        );
    }

    private static double value(
        Map<MetricCode, MetricEstimateV2> metrics,
        MetricCode code
    ) {
        MetricEstimateV2 metric = metrics.get(code);
        return metric == null || metric.status() != MetricStatus.DEFINED
            ? Double.NaN : metric.value();
    }

    private static MetricDirection direction(MetricCode metric) {
        return switch (metric) {
            case FALSE_POSITIVE_RATE, FALSE_NEGATIVE_RATE,
                 FALSE_DISCOVERY_RATE, ABSTAIN_RATE, ERROR_RATE,
                 MISSING_RATE -> MetricDirection.LOWER_IS_BETTER;
            default -> MetricDirection.HIGHER_IS_BETTER;
        };
    }

    private static long percentile(List<Long> sorted, double probability) {
        if (sorted.size() == 1) return sorted.getFirst();
        double position = probability * (sorted.size() - 1);
        int lower = (int) Math.floor(position);
        int upper = (int) Math.ceil(position);
        if (lower == upper) return sorted.get(lower);
        double fraction = position - lower;
        return Math.round(
            sorted.get(lower) * (1 - fraction) + sorted.get(upper) * fraction
        );
    }

    private static Policy policy(JsonNode value) {
        JsonNode mappingNode = value.path("outcomeMapping");
        if (!mappingNode.isObject()) {
            throw failure("POLICY_OUTCOME_MAPPING_MISSING");
        }
        Map<String, OutcomeClass> mapping = new LinkedHashMap<>();
        mappingNode.fields().forEachRemaining(entry -> {
            String source = normalizeOutcome(entry.getKey());
            String target = normalizeOutcome(entry.getValue().asText());
            OutcomeClass mapped = switch (target) {
                case "POSITIVE" -> OutcomeClass.POSITIVE;
                case "NEGATIVE" -> OutcomeClass.NEGATIVE;
                case "ABSTAIN", "ABSTAINED", "NOT_APPLICABLE" ->
                    OutcomeClass.ABSTAINED;
                default -> throw failure("POLICY_OUTCOME_MAPPING_INVALID");
            };
            mapping.put(source, mapped);
        });
        if (!mapping.containsValue(OutcomeClass.POSITIVE)
            || !mapping.containsValue(OutcomeClass.NEGATIVE)
            || !mapping.containsValue(OutcomeClass.ABSTAINED)) {
            throw failure("POLICY_OUTCOME_MAPPING_INCOMPLETE");
        }
        NumericMapping numericMapping = numericMapping(
            value.path("numericOutcomeMapping")
        );
        JsonNode statistical = value.path("statisticalPolicy");
        JsonNode technical = value.path("technicalPolicy");
        if (!statistical.isObject() || !technical.isObject()) {
            throw failure("POLICY_STATISTICAL_OR_TECHNICAL_CONFIG_MISSING");
        }
        Map<MetricCode, Double> hardSlos = new LinkedHashMap<>();
        JsonNode hardSloNode = technical.path("hardSlos");
        if (hardSloNode.isObject()) {
            hardSloNode.fields().forEachRemaining(entry -> {
                try {
                    hardSlos.put(
                        MetricCode.valueOf(entry.getKey()),
                        entry.getValue().doubleValue()
                    );
                } catch (RuntimeException invalid) {
                    throw failure("POLICY_HARD_SLO_INVALID");
                }
            });
        }
        return new Policy(
            Map.copyOf(mapping), numericMapping,
            requiredRate(technical, "coverageFloor"),
            requiredRate(technical, "decisionCoverageFloor"),
            requiredRate(technical, "abstainRateCeiling"),
            requiredNonNegativeInt(technical, "unexpectedMissingCeiling"),
            requiredNonNegativeInt(technical, "unexpectedErrorCeiling"),
            Map.copyOf(hardSlos),
            technical.path("costGateRequired").asBoolean(false),
            requiredProbability(statistical, "confidenceLevel"),
            requiredBootstrap(statistical, "bootstrapReplications"),
            requiredLong(statistical, "deterministicSeed"),
            riskBeta(value.path("riskMode").asText())
        );
    }

    private static NumericMapping numericMapping(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) return null;
        if (!value.isObject()) {
            throw failure("POLICY_NUMERIC_OUTCOME_MAPPING_INVALID");
        }
        double threshold = requiredNumber(value, "threshold");
        if (!(threshold > 0 && threshold < 1)) {
            throw failure("POLICY_NUMERIC_OUTCOME_MAPPING_INVALID");
        }
        OutcomeClass below = binaryOutcome(text(value, "belowThreshold"));
        OutcomeClass above = binaryOutcome(text(value, "atOrAboveThreshold"));
        if (below == above) {
            throw failure("POLICY_NUMERIC_OUTCOME_MAPPING_INVALID");
        }
        return new NumericMapping(threshold, below, above);
    }

    private static OutcomeClass binaryOutcome(String value) {
        return switch (normalizeOutcome(value)) {
            case "POSITIVE" -> OutcomeClass.POSITIVE;
            case "NEGATIVE" -> OutcomeClass.NEGATIVE;
            default -> throw failure("POLICY_NUMERIC_OUTCOME_MAPPING_INVALID");
        };
    }

    private static double riskBeta(String riskMode) {
        return switch (riskMode) {
            case "BALANCED" -> 1.0;
            case "FN_SENSITIVE" -> 2.0;
            case "FP_SENSITIVE" -> 0.5;
            default -> throw failure("POLICY_RISK_MODE_INVALID");
        };
    }

    private static double requiredRate(JsonNode node, String field) {
        double value = requiredNumber(node, field);
        if (value < 0 || value > 1) {
            throw failure("POLICY_TECHNICAL_RATE_INVALID");
        }
        return value;
    }

    private static double requiredProbability(JsonNode node, String field) {
        double value = requiredNumber(node, field);
        if (value <= 0 || value >= 1) {
            throw failure("POLICY_STATISTICAL_RATE_INVALID");
        }
        return value;
    }

    private static double requiredNumber(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isNumber() || !Double.isFinite(value.doubleValue())) {
            throw failure("POLICY_REQUIRED_NUMBER_MISSING");
        }
        return value.doubleValue();
    }

    private static int requiredNonNegativeInt(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.canConvertToInt() || value.intValue() < 0) {
            throw failure("POLICY_TECHNICAL_CEILING_INVALID");
        }
        return value.intValue();
    }

    private static int requiredBootstrap(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.canConvertToInt() || value.intValue() < 100) {
            throw failure("POLICY_BOOTSTRAP_INVALID");
        }
        return value.intValue();
    }

    private static long requiredLong(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.canConvertToLong()) {
            throw failure("POLICY_DETERMINISTIC_SEED_MISSING");
        }
        return value.longValue();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().isBlank()) {
            throw failure("EVALUATOR_OUTCOME_MISSING");
        }
        return value.asText();
    }

    private static String normalizeOutcome(String value) {
        if (value == null || value.isBlank()) {
            throw failure("POLICY_OUTCOME_MAPPING_INVALID");
        }
        return value.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private static UUID deterministicId(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    private static boolean sha256(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private static String requireWorker(String value) {
        String worker = Objects.requireNonNull(value, "workerId").trim();
        if (worker.isEmpty() || worker.length() > 255) {
            throw new IllegalArgumentException("invalid workerId");
        }
        return worker;
    }

    private static ProjectionFailure failure(String code) {
        return new ProjectionFailure(code);
    }

    private enum OutcomeClass { POSITIVE, NEGATIVE, ABSTAINED }

    private record ItemProjection(
        List<BinaryObservation> observations,
        boolean invalidSamplingWeight
    ) {
    }

    private record UsageProjection(
        List<UsageFact> facts,
        List<MetricEstimateV2> metrics,
        CostAttributionStatus costStatus
    ) {
    }

    private record Policy(
        Map<String, OutcomeClass> outcomeMapping,
        NumericMapping numericOutcomeMapping,
        double coverageFloor,
        double decisionCoverageFloor,
        double abstainRateCeiling,
        int unexpectedMissingCeiling,
        int unexpectedErrorCeiling,
        Map<MetricCode, Double> hardSlos,
        boolean costGateRequired,
        double confidenceLevel,
        int bootstrapReplications,
        long deterministicSeed,
        double fBeta
    ) {
        private OutcomeClass outcome(String value) {
            OutcomeClass result = outcomeMapping.get(normalizeOutcome(value));
            if (result == null) {
                throw failure("POLICY_OUTCOME_MAPPING_INCOMPLETE");
            }
            return result;
        }

        private OutcomeClass prediction(JsonNode value) {
            String decision = text(value, "decision");
            JsonNode score = value.path("score");
            if ("ABSTAIN".equals(normalizeOutcome(decision)) && score.isNumber()) {
                if (numericOutcomeMapping == null) {
                    throw failure("POLICY_NUMERIC_OUTCOME_MAPPING_REQUIRED");
                }
                double numeric = score.doubleValue();
                if (!Double.isFinite(numeric) || numeric < 0 || numeric > 1) {
                    throw failure("EVALUATOR_NUMERIC_SCORE_INVALID");
                }
                return numeric < numericOutcomeMapping.threshold()
                    ? numericOutcomeMapping.belowThreshold()
                    : numericOutcomeMapping.atOrAboveThreshold();
            }
            return outcome(decision);
        }
    }

    private record NumericMapping(
        double threshold,
        OutcomeClass belowThreshold,
        OutcomeClass atOrAboveThreshold
    ) {
    }

    private static final class ProjectionFailure extends RuntimeException {
        private final String code;

        private ProjectionFailure(String code) {
            super(code);
            this.code = code;
        }
    }
}
