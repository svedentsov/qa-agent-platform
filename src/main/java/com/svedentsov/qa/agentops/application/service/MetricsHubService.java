package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.MetricsHubResponse;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MetricsHubService {

    private final AgentOpsScorecardRepository scorecardRepository;
    private final ScoringRuleResolver scoringRuleResolver;
    private final ScorecardService scorecardService;
    private final AgentOpsRecommendationService recommendationService;
    private final MetricsHubSnapshotService snapshotService;
    private final EvaluationModelVersionResolver modelVersionResolver;

    public Mono<MetricsHubResponse> getMetricsHub(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            Instant start,
            Instant end
    ) {
        return getMetricsHub(modelVersionId, projectId, agentName, start, end, null, null, null, true);
    }

    public Mono<MetricsHubResponse> getMetricsHub(
            UUID modelVersionId,
            UUID projectId,
            String agentName,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            UUID compareModelVersionId,
            boolean useCache
    ) {
        return modelVersionResolver.resolvePublished(modelVersionId, projectId)
                .flatMap(version -> {
                    UUID resolvedVersionId = version.getId();
                    Mono<MetricsHubResponse> liveResponse = buildLiveMetricsHub(
                            resolvedVersionId,
                            projectId,
                            agentName,
                            start,
                            end,
                            compareStart,
                            compareEnd,
                            compareModelVersionId
                    ).flatMap(response -> snapshotService
                            .save(resolvedVersionId, projectId, agentName, start, end, compareStart, compareEnd, compareModelVersionId, response, 300)
                            .thenReturn(response));

                    if (!useCache) {
                        return liveResponse;
                    }

                    return snapshotService.findActual(
                                    resolvedVersionId,
                                    projectId,
                                    agentName,
                                    start,
                                    end,
                                    compareStart,
                                    compareEnd,
                                    compareModelVersionId
                            )
                            .switchIfEmpty(liveResponse);
                });
    }

    private Mono<MetricsHubResponse> buildLiveMetricsHub(
            UUID resolvedVersionId,
            UUID projectId,
            String agentName,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            UUID compareModelVersionId
    ) {

        Mono<List<RecommendationResponse>> recommendationsMono = recommendationService
                .getRecommendations(projectId, agentName, "open", 5)
                .collectList();

        return scorecardRepository.findLatest(
                        resolvedVersionId,
                        projectId,
                        agentName,
                        toOffset(start),
                        toOffset(end)
                )
                .map(scorecardService::mapScorecard)
                .map(scorecard -> buildFromScorecard(resolvedVersionId, scorecard, List.<RecommendationResponse>of()))
                .switchIfEmpty(buildNoDataHub(resolvedVersionId))
                .flatMap(response -> withCompare(response, projectId, agentName, start, end, compareStart, compareEnd, compareModelVersionId))
                .zipWith(recommendationsMono)
                .map(tuple -> withRecommendations(tuple.getT1(), tuple.getT2()));
    }

    private Mono<MetricsHubResponse> buildNoDataHub(UUID modelVersionId) {
        return scoringRuleResolver.resolve(modelVersionId)
                .map(rules -> {
                    List<MetricsHubResponse.MetricScoreRowDto> rows = rules.stream()
                            .map(rule -> MetricsHubResponse.MetricScoreRowDto.builder()
                                    .metricCode(rule.metricCode())
                                    .metricName(rule.metricName())
                                    .groupCode(rule.groupCode())
                                    .groupName(rule.groupName())
                                    .rawValue(null)
                                    .normalizedScore(null)
                                    .weightPercent(rule.weightPercent())
                                    .contribution(BigDecimal.ZERO)
                                    .status("no_data")
                                    .hardGate(rule.hardGate())
                                    .build())
                            .toList();

                    return MetricsHubResponse.builder()
                            .headerMeta(header(modelVersionId, "no-scorecard"))
                            .scoreSummary(MetricsHubResponse.ScoreSummaryDto.builder()
                                    .totalScore(BigDecimal.ZERO)
                                    .verdict("no_data")
                                    .persistedScorecard(false)
                                    .build())
                            .compareSummary(null)
                            .metrics(rows)
                            .hardGateResults(List.of())
                            .topContributors(List.of())
                            .recommendations(List.of())
                            .build();
                });
    }

    private MetricsHubResponse buildFromScorecard(
            UUID modelVersionId,
            ScorecardResponse scorecard,
            List<RecommendationResponse> recommendations
    ) {
        List<MetricsHubResponse.MetricScoreRowDto> metricRows = scorecard.metricScores().stream()
                .map(this::mapMetricRow)
                .toList();
        List<MetricsHubResponse.TopContributorDto> topContributors = scorecard.metricScores().stream()
                .filter(score -> score.contribution() != null)
                .sorted(Comparator.comparing(ScoringSimulationResponse.MetricScoreDto::contribution).reversed())
                .limit(3)
                .map(score -> MetricsHubResponse.TopContributorDto.builder()
                        .metricCode(score.metricCode())
                        .metricName(score.metricName())
                        .contribution(score.contribution())
                        .build())
                .toList();

        return MetricsHubResponse.builder()
                .headerMeta(header(modelVersionId, "scorecard"))
                .scoreSummary(MetricsHubResponse.ScoreSummaryDto.builder()
                        .totalScore(scorecard.totalScore())
                        .verdict(scorecard.verdict())
                        .persistedScorecard(true)
                        .build())
                .compareSummary(null)
                .metrics(metricRows)
                .hardGateResults(scorecard.hardGateResults())
                .topContributors(topContributors)
                .recommendations(recommendations)
                .build();
    }

    private MetricsHubResponse withRecommendations(MetricsHubResponse response, List<RecommendationResponse> recommendations) {
        return MetricsHubResponse.builder()
                .headerMeta(response.headerMeta())
                .scoreSummary(response.scoreSummary())
                .compareSummary(response.compareSummary())
                .metrics(response.metrics())
                .hardGateResults(response.hardGateResults())
                .topContributors(response.topContributors())
                .recommendations(recommendations)
                .build();
    }

    private MetricsHubResponse.MetricScoreRowDto mapMetricRow(ScoringSimulationResponse.MetricScoreDto score) {
        return MetricsHubResponse.MetricScoreRowDto.builder()
                .metricCode(score.metricCode())
                .metricName(score.metricName())
                .groupCode(score.groupCode())
                .groupName(score.groupName())
                .rawValue(score.rawValue())
                .normalizedScore(score.normalizedScore())
                .weightPercent(score.weightPercent())
                .contribution(score.contribution())
                .status(score.status())
                .hardGate(score.hardGate())
                .build();
    }

    private Mono<MetricsHubResponse> withCompare(
            MetricsHubResponse response,
            UUID projectId,
            String agentName,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            UUID compareModelVersionId
    ) {
        boolean hasComparePeriod = compareStart != null || compareEnd != null;
        boolean hasCompareModel = compareModelVersionId != null;
        if (!hasComparePeriod && !hasCompareModel) {
            return Mono.just(response);
        }

        UUID baselineVersionId = hasCompareModel ? compareModelVersionId : response.headerMeta().modelVersionId();
        Instant baselineStart = hasComparePeriod ? compareStart : start;
        Instant baselineEnd = hasComparePeriod ? compareEnd : end;

        return scorecardRepository.findLatest(
                        baselineVersionId,
                        projectId,
                        agentName,
                        toOffset(baselineStart),
                        toOffset(baselineEnd)
                )
                .map(scorecardService::mapScorecard)
                .map(baseline -> applyCompare(response, baseline, compareMode(hasComparePeriod, hasCompareModel)))
                .switchIfEmpty(Mono.just(applyMissingCompare(response, compareMode(hasComparePeriod, hasCompareModel))));
    }

    private MetricsHubResponse applyCompare(
            MetricsHubResponse response,
            ScorecardResponse baseline,
            String mode
    ) {
        Map<String, ScoringSimulationResponse.MetricScoreDto> baselineMetrics = baseline.metricScores().stream()
                .collect(Collectors.toMap(ScoringSimulationResponse.MetricScoreDto::metricCode, Function.identity(), (left, right) -> left));

        List<MetricsHubResponse.MetricScoreRowDto> rows = response.metrics().stream()
                .map(row -> {
                    ScoringSimulationResponse.MetricScoreDto baselineMetric = baselineMetrics.get(row.metricCode());
                    BigDecimal scoreDelta = delta(row.normalizedScore(), baselineMetric == null ? null : baselineMetric.normalizedScore());
                    return MetricsHubResponse.MetricScoreRowDto.builder()
                            .metricCode(row.metricCode())
                            .metricName(row.metricName())
                            .groupCode(row.groupCode())
                            .groupName(row.groupName())
                            .rawValue(row.rawValue())
                            .normalizedScore(row.normalizedScore())
                            .weightPercent(row.weightPercent())
                            .contribution(row.contribution())
                            .compareNormalizedScore(baselineMetric == null ? null : baselineMetric.normalizedScore())
                            .compareContribution(baselineMetric == null ? null : baselineMetric.contribution())
                            .scoreDelta(scoreDelta)
                            .compareStatus(compareStatus(scoreDelta))
                            .status(row.status())
                            .hardGate(row.hardGate())
                            .build();
                })
                .toList();
        BigDecimal scoreDelta = delta(response.scoreSummary().totalScore(), baseline.totalScore());
        return MetricsHubResponse.builder()
                .headerMeta(response.headerMeta())
                .scoreSummary(MetricsHubResponse.ScoreSummaryDto.builder()
                        .totalScore(response.scoreSummary().totalScore())
                        .verdict(response.scoreSummary().verdict())
                        .persistedScorecard(response.scoreSummary().persistedScorecard())
                        .compareScore(baseline.totalScore())
                        .scoreDelta(scoreDelta)
                        .build())
                .compareSummary(MetricsHubResponse.CompareSummaryDto.builder()
                        .mode(mode)
                        .baselineFound(true)
                        .currentScore(response.scoreSummary().totalScore())
                        .baselineScore(baseline.totalScore())
                        .scoreDelta(scoreDelta)
                        .baselineVerdict(baseline.verdict())
                        .build())
                .metrics(rows)
                .hardGateResults(response.hardGateResults())
                .topContributors(response.topContributors())
                .recommendations(response.recommendations())
                .build();
    }

    private MetricsHubResponse applyMissingCompare(MetricsHubResponse response, String mode) {
        return MetricsHubResponse.builder()
                .headerMeta(response.headerMeta())
                .scoreSummary(response.scoreSummary())
                .compareSummary(MetricsHubResponse.CompareSummaryDto.builder()
                        .mode(mode)
                        .baselineFound(false)
                        .currentScore(response.scoreSummary().totalScore())
                        .build())
                .metrics(response.metrics())
                .hardGateResults(response.hardGateResults())
                .topContributors(response.topContributors())
                .recommendations(response.recommendations())
                .build();
    }

    private String compareMode(boolean hasComparePeriod, boolean hasCompareModel) {
        if (hasComparePeriod && hasCompareModel) {
            return "period_and_model_version";
        }
        return hasCompareModel ? "model_version" : "period";
    }

    private BigDecimal delta(BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null) {
            return null;
        }
        return current.subtract(baseline);
    }

    private String compareStatus(BigDecimal delta) {
        if (delta == null) {
            return "no_baseline";
        }
        int sign = delta.compareTo(BigDecimal.ZERO);
        if (sign > 0) {
            return "up";
        }
        if (sign < 0) {
            return "down";
        }
        return "flat";
    }

    private MetricsHubResponse.HeaderMetaDto header(UUID modelVersionId, String freshness) {
        return MetricsHubResponse.HeaderMetaDto.builder()
                .generatedAt(Instant.now())
                .modelVersionId(modelVersionId)
                .dataFreshness(freshness)
                .build();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }
}
