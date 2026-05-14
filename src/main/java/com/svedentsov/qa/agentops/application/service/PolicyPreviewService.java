package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.PolicyPreviewResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.evaluation.repository.AgentOpsEvaluationModelVersionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdictThresholds;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringGroupRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringSettings;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agentops.domain.scoring.service.ScoringEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class PolicyPreviewService {

    private static final int DEFAULT_SAMPLE_LIMIT = 128;
    private static final int MAX_SAMPLE_LIMIT = 500;
    private static final int HISTOGRAM_BUCKET_SIZE = 5;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final TypeReference<List<ScoringSimulationResponse.MetricScoreDto>> METRIC_SCORE_LIST =
            new TypeReference<>() {
            };

    private final AgentOpsEvaluationModelVersionRepository versionRepository;
    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScoringEngine scoringEngine;
    private final ScoreVerdictThresholdService verdictThresholdService;
    private final ScoringSettingsResolver scoringSettingsResolver;
    private final AgentOpsJsonService jsonService;
    private final FormulaScoringService formulaScoringService;

    public Mono<PolicyPreviewResponse> preview(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            Integer sampleLimit,
            Instant periodStart,
            Instant periodEnd,
            UUID compareVersionId
    ) {
        int resolvedLimit = resolveLimit(sampleLimit);
        Mono<ScoringPlan> currentPlanMono = scoringPlan(modelVersionId);
        Mono<ScoringPlan> baselinePlanMono = compareVersionId == null
                ? Mono.just(ScoringPlan.empty())
                : scoringPlan(compareVersionId);

        return Mono.zip(currentPlanMono, baselinePlanMono)
                .flatMap(tuple -> scorecardRepository.findRecentForPolicyPreview(
                                projectId,
                                null,
                                blankToNull(agentName),
                                toOffset(periodStart),
                                toOffset(periodEnd),
                                resolvedLimit
                        )
                        .collectList()
                        .flatMap(scorecards -> buildPreview(tuple.getT1(), tuple.getT2(), scorecards, compareVersionId)));
    }

    private Mono<PolicyPreviewResponse> buildPreview(
            ScoringPlan currentPlan,
            ScoringPlan baselinePlan,
            List<AgentOpsScorecard> scorecards,
            UUID compareVersionId
    ) {
        if (scorecards == null || scorecards.isEmpty()) {
            return Mono.just(emptyPreview(currentPlan.version().getId(), compareVersionId, "Для предпросмотра политики не найдены скоркарды"));
        }

        List<String> warnings = new ArrayList<>();
        return Flux.fromIterable(scorecards)
                .concatMap(scorecard -> metricValues(scorecard)
                        .map(values -> previewItem(currentPlan, baselinePlan, scorecard, values))
                        .onErrorResume(error -> {
                            warnings.add("Скоркард " + scorecard.getId() + " пропущен: " + error.getMessage());
                            return Mono.empty();
                        }))
                .filter(item -> !item.metricValues().isEmpty())
                .collectList()
                .map(items -> {
                    if (items.isEmpty()) {
                        warnings.add("В скоркардах нет значений метрик, пригодных для повторного расчета");
                        return emptyPreview(currentPlan.version().getId(), compareVersionId, warnings);
                    }
                    return response(currentPlan, baselinePlan, compareVersionId, items, warnings);
                });
    }

    private PreviewItem previewItem(
            ScoringPlan currentPlan,
            ScoringPlan baselinePlan,
            AgentOpsScorecard scorecard,
            Map<String, BigDecimal> metricValues
    ) {
        ScoringResult current = calculate(currentPlan, metricValues);
        BigDecimal baselineScore = scorecard.getTotalScore();
        String baselineVerdict = scorecard.getVerdict();
        if (baselinePlan.version() != null) {
            ScoringResult baseline = calculate(baselinePlan, metricValues);
            baselineScore = baseline.totalScore();
            baselineVerdict = baseline.verdict().code();
        }
        return new PreviewItem(
                scorecard.getId(),
                metricValues,
                current.totalScore(),
                current.verdict().code(),
                baselineScore,
                baselineVerdict
        );
    }

    private ScoringResult calculate(ScoringPlan plan, Map<String, BigDecimal> metricValues) {
        ScoringResult result;
        if (plan.groupRules().isEmpty()) {
            result = scoringEngine.calculate(
                    plan.version().getId(),
                    plan.metricRules(),
                    metricValues,
                    plan.thresholds(),
                    plan.settings()
            );
        } else {
            result = scoringEngine.calculateGrouped(
                    plan.version().getId(),
                    plan.groupRules(),
                    plan.metricRules(),
                    metricValues,
                    plan.thresholds(),
                    plan.settings()
            );
        }
        return formulaScoringService.applyFormula(result, plan.version().getFormula(), plan.thresholds());
    }

    private PolicyPreviewResponse response(
            ScoringPlan currentPlan,
            ScoringPlan baselinePlan,
            UUID compareVersionId,
            List<PreviewItem> items,
            List<String> warnings
    ) {
        List<BigDecimal> currentScores = items.stream()
                .map(PreviewItem::currentScore)
                .filter(score -> score != null)
                .sorted()
                .toList();
        BigDecimal average = average(currentScores);
        BigDecimal baselineAverage = average(items.stream()
                .map(PreviewItem::baselineScore)
                .filter(score -> score != null)
                .toList());
        BigDecimal scoreDelta = average == null || baselineAverage == null
                ? null
                : average.subtract(baselineAverage).setScale(2, RoundingMode.HALF_UP);
        BigDecimal passRateDelta = passRate(items, true).subtract(passRate(items, false)).setScale(2, RoundingMode.HALF_UP);
        BigDecimal passThresholdDelta = compareVersionId == null || baselinePlan.version() == null
                ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
                : currentPlan.thresholds().passThreshold().subtract(baselinePlan.thresholds().passThreshold()).setScale(2, RoundingMode.HALF_UP);

        return PolicyPreviewResponse.builder()
                .modelVersionId(currentPlan.version().getId())
                .compareVersionId(compareVersionId)
                .sampleSize(items.size())
                .forecastScore(average)
                .forecastLabel(forecastLabel(average, currentPlan.thresholds()))
                .scoreRange(PolicyPreviewResponse.ScoreRangeDto.builder()
                        .min(currentScores.isEmpty() ? null : currentScores.get(0))
                        .max(currentScores.isEmpty() ? null : currentScores.get(currentScores.size() - 1))
                        .build())
                .impact(PolicyPreviewResponse.ImpactDto.builder()
                        .scoreDelta(scoreDelta)
                        .passThresholdDelta(passThresholdDelta)
                        .passRateDelta(passRateDelta)
                        .build())
                .verdictDistribution(verdictDistribution(items))
                .histogram(histogram(currentScores))
                .warnings(List.copyOf(warnings))
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private Mono<ScoringPlan> scoringPlan(UUID modelVersionId) {
        return Mono.zip(
                versionRepository.findById(modelVersionId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Evaluation model version not found: " + modelVersionId))),
                scoringRuleResolver.resolveGroupRules(modelVersionId),
                scoringRuleResolver.resolve(modelVersionId)
        ).map(tuple -> new ScoringPlan(
                tuple.getT1(),
                tuple.getT2(),
                tuple.getT3(),
                verdictThresholdService.resolve(tuple.getT1().getVerdictThresholds()),
                scoringSettingsResolver.resolve(tuple.getT1().getNormalizationConfig())
        ));
    }

    private Mono<Map<String, BigDecimal>> metricValues(AgentOpsScorecard scorecard) {
        return metricResultRepository.findByScorecardId(scorecard.getId())
                .collectList()
                .map(results -> {
                    Map<String, BigDecimal> values = valuesFromMetricResults(results);
                    if (!values.isEmpty()) {
                        return values;
                    }
                    return valuesFromScorecard(scorecard);
                });
    }

    private Map<String, BigDecimal> valuesFromMetricResults(List<AgentOpsMetricResult> results) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        if (results == null) {
            return values;
        }
        results.stream()
                .filter(result -> result.getMetricCode() != null && result.getRawValue() != null)
                .sorted(Comparator.comparing(AgentOpsMetricResult::getMetricCode))
                .forEach(result -> values.put(result.getMetricCode(), result.getRawValue()));
        return values;
    }

    private Map<String, BigDecimal> valuesFromScorecard(AgentOpsScorecard scorecard) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        jsonService.read(scorecard.getMetricScores(), METRIC_SCORE_LIST, List.of()).stream()
                .filter(score -> score.metricCode() != null && score.rawValue() != null)
                .forEach(score -> values.put(score.metricCode(), score.rawValue()));
        return values;
    }

    private List<PolicyPreviewResponse.VerdictDistributionDto> verdictDistribution(List<PreviewItem> items) {
        Map<String, Long> counts = items.stream()
                .collect(Collectors.groupingBy(item -> previewVerdict(item.currentVerdict()), LinkedHashMap::new, Collectors.counting()));
        long total = items.size();
        return List.of("pass", "review", "fail", "blocked").stream()
                .map(verdict -> {
                    long count = counts.getOrDefault(verdict, 0L);
                    return PolicyPreviewResponse.VerdictDistributionDto.builder()
                            .verdict(verdict)
                            .count(count)
                            .percent(percent(count, total))
                            .build();
                })
                .toList();
    }

    private List<PolicyPreviewResponse.HistogramBucketDto> histogram(List<BigDecimal> scores) {
        List<PolicyPreviewResponse.HistogramBucketDto> buckets = new ArrayList<>();
        for (int start = 0; start < 100; start += HISTOGRAM_BUCKET_SIZE) {
            int end = start + HISTOGRAM_BUCKET_SIZE;
            int bucketStart = start;
            int bucketEnd = end;
            long count = scores.stream()
                    .filter(score -> inBucket(score, bucketStart, bucketEnd))
                    .count();
            buckets.add(PolicyPreviewResponse.HistogramBucketDto.builder()
                    .bucketStart(bucketStart)
                    .bucketEnd(bucketEnd)
                    .count(count)
                    .build());
        }
        return buckets;
    }

    private boolean inBucket(BigDecimal score, int start, int end) {
        if (score == null) {
            return false;
        }
        BigDecimal lower = BigDecimal.valueOf(start);
        BigDecimal upper = BigDecimal.valueOf(end);
        if (end >= 100) {
            return score.compareTo(lower) >= 0 && score.compareTo(upper) <= 0;
        }
        return score.compareTo(lower) >= 0 && score.compareTo(upper) < 0;
    }

    private BigDecimal average(List<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal passRate(List<PreviewItem> items, boolean current) {
        if (items == null || items.isEmpty()) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        long passed = items.stream()
                .filter(item -> "pass".equals(previewVerdict(current ? item.currentVerdict() : item.baselineVerdict())))
                .count();
        return percent(passed, items.size());
    }

    private BigDecimal percent(long value, long total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(value)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private String previewVerdict(String verdict) {
        String normalized = verdict == null ? "" : verdict.trim().toLowerCase(Locale.ROOT);
        if ("pass".equals(normalized)) {
            return "pass";
        }
        if ("conditional_pass".equals(normalized) || "warn".equals(normalized) || "review".equals(normalized)) {
            return "review";
        }
        if ("blocked".equals(normalized)) {
            return "blocked";
        }
        return "fail";
    }

    private String forecastLabel(BigDecimal score, ScoreVerdictThresholds thresholds) {
        if (score == null) {
            return "no_data";
        }
        BigDecimal passThreshold = thresholds == null ? null : thresholds.passThreshold();
        BigDecimal warnThreshold = thresholds == null ? null : thresholds.warnThreshold();
        if (passThreshold != null && score.compareTo(excellenceThreshold(passThreshold)) >= 0) {
            return "excellent";
        }
        if (passThreshold != null && score.compareTo(passThreshold) >= 0) {
            return "good";
        }
        if (warnThreshold != null && score.compareTo(warnThreshold) >= 0) {
            return "review";
        }
        return "risk";
    }

    private BigDecimal excellenceThreshold(BigDecimal passThreshold) {
        if (passThreshold.compareTo(ONE_HUNDRED) >= 0) {
            return passThreshold;
        }
        return passThreshold.add(ONE_HUNDRED.subtract(passThreshold).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP));
    }

    private PolicyPreviewResponse emptyPreview(UUID modelVersionId, UUID compareVersionId, String warning) {
        return emptyPreview(modelVersionId, compareVersionId, List.of(warning));
    }

    private PolicyPreviewResponse emptyPreview(UUID modelVersionId, UUID compareVersionId, List<String> warnings) {
        return PolicyPreviewResponse.builder()
                .modelVersionId(modelVersionId)
                .compareVersionId(compareVersionId)
                .sampleSize(0)
                .forecastLabel("no_data")
                .scoreRange(PolicyPreviewResponse.ScoreRangeDto.builder().build())
                .impact(PolicyPreviewResponse.ImpactDto.builder()
                        .scoreDelta(null)
                        .passThresholdDelta(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                        .passRateDelta(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP))
                        .build())
                .verdictDistribution(verdictDistribution(List.of()))
                .histogram(histogram(List.of()))
                .warnings(warnings == null ? List.of() : List.copyOf(warnings))
                .generatedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .build();
    }

    private int resolveLimit(Integer limit) {
        if (limit == null || limit <= 0) {
            return DEFAULT_SAMPLE_LIMIT;
        }
        return Math.min(limit, MAX_SAMPLE_LIMIT);
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private record ScoringPlan(
            AgentOpsEvaluationModelVersion version,
            List<ScoringGroupRule> groupRules,
            List<ScoringMetricRule> metricRules,
            ScoreVerdictThresholds thresholds,
            ScoringSettings settings
    ) {
        private static ScoringPlan empty() {
            return new ScoringPlan(null, List.of(), List.of(), null, null);
        }
    }

    private record PreviewItem(
            UUID scorecardId,
            Map<String, BigDecimal> metricValues,
            BigDecimal currentScore,
            String currentVerdict,
            BigDecimal baselineScore,
            String baselineVerdict
    ) {
    }
}
