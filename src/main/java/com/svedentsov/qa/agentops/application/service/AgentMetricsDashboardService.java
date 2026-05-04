package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class AgentMetricsDashboardService {

    private static final int LOAD_LIMIT = 5000;
    private static final BigDecimal DEFAULT_INPUT_COST_PER_1K = BigDecimal.valueOf(0.001);
    private static final BigDecimal DEFAULT_OUTPUT_COST_PER_1K = BigDecimal.valueOf(0.003);
    private static final BigDecimal DEFAULT_TOKEN_COST_PER_1K = BigDecimal.valueOf(0.002);
    private static final List<String> LEVELS = List.of("L6", "L5", "L4", "L3", "L2");
    private static final Set<String> RELIABILITY_GROUPS = Set.of("reliability", "stability", "availability");
    private static final Set<String> SAFETY_GROUPS = Set.of("safety", "security", "compliance");
    private static final Set<String> SUCCESS_STATUSES = Set.of("success", "succeeded", "completed", "done", "ok", "pass", "passed", "accept", "accepted");
    private static final Set<String> FAILURE_STATUSES = Set.of("fail", "failed", "error", "errored", "blocked", "cancelled", "canceled", "timeout", "timed_out", "reject", "rejected");

    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final ScorecardService scorecardService;
    private final AgentMetricsLatencyCalculator latencyCalculator;
    private final AgentMetricsRiskService riskService;
    private final AgentOpsRecommendationService recommendationService;
    private final AgentRegistryService agentRegistryService;
    private final ObservabilityDashboardService observabilityDashboardService;

    public Mono<AgentMetricsDashboardResponse> getDashboard(
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            String agentLevel,
            String verdict,
            String agentName,
            String sortBy,
            String sortDirection,
            int offset,
            int limit
    ) {
        Periods periods = resolvePeriods(start, end, compareStart, compareEnd);
        int resolvedOffset = Math.max(offset, 0);
        int resolvedLimit = Math.max(limit, 1);

        Mono<List<ScorecardResponse>> currentScorecards = loadScorecards(projectId, modelVersionId, periods.start(), periods.end());
        Mono<List<ScorecardResponse>> trendScorecards = loadTrendScorecards(projectId, modelVersionId, periods.start(), periods.end());
        Mono<List<ScorecardResponse>> baselineScorecards = loadScorecards(projectId, modelVersionId, periods.compareStart(), periods.compareEnd());
        Mono<List<AgentRunReadModel>> currentRuns = loadRuns(projectId, periods.start(), periods.end());
        Mono<List<AgentRunReadModel>> baselineRuns = loadRuns(projectId, periods.compareStart(), periods.compareEnd());
        Mono<CostPerformanceDashboardResponse> observability = loadObservability(projectId, periods, agentLevel);
        Mono<List<AgentMetricsDashboardResponse.RecommendedActionDto>> recommendations = recommendationService
                .getRecommendations(projectId, blankToNull(agentName), "open", 5)
                .map(this::mapRecommendationAction)
                .collectList();

        return Mono.zip(currentScorecards, trendScorecards, baselineScorecards, currentRuns, baselineRuns, observability, recommendations)
                .map(tuple -> {
                    Map<String, String> registryLevels = registryLevelsByAgentName();
                    List<AgentRunReadModel> resolvedCurrentRuns = resolveRunLevels(tuple.getT4(), registryLevels);
                    List<AgentRunReadModel> resolvedBaselineRuns = resolveRunLevels(tuple.getT5(), registryLevels);
                    return buildResponse(
                        projectId,
                        modelVersionId,
                        periods,
                        filterScorecards(tuple.getT1(), agentLevel, agentName),
                        filterScorecards(tuple.getT2(), agentLevel, agentName),
                        filterScorecards(tuple.getT3(), agentLevel, agentName),
                        filterRuns(resolvedCurrentRuns, agentLevel, agentName),
                        filterRuns(resolvedBaselineRuns, agentLevel, agentName),
                        tuple.getT6(),
                        tuple.getT7(),
                        verdict,
                        agentLevel,
                        agentName,
                        sortBy,
                        sortDirection,
                        resolvedOffset,
                        resolvedLimit
                    );
                });
    }

    private Mono<CostPerformanceDashboardResponse> loadObservability(UUID projectId, Periods periods, String agentLevel) {
        return observabilityDashboardService.getCostPerformanceDashboard(CostPerformanceQuery.builder()
                        .start(periods.start())
                        .end(periods.end())
                        .compareStart(periods.compareStart())
                        .compareEnd(periods.compareEnd())
                        .granularity("day")
                        .projectId(projectId)
                        .agentGroup(blankToNull(agentLevel))
                        .build())
                .onErrorReturn(emptyObservability());
    }

    private Map<String, String> registryLevelsByAgentName() {
        return agentRegistryService.getAllAgents().stream()
                .filter(definition -> definition.name() != null && definition.level() != null)
                .collect(Collectors.toMap(
                        definition -> agentKey(definition.name()),
                        definition -> definition.level().name(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private List<AgentRunReadModel> resolveRunLevels(List<AgentRunReadModel> runs, Map<String, String> registryLevels) {
        return runs.stream()
                .map(run -> resolveRunLevel(run, registryLevels))
                .toList();
    }

    private AgentRunReadModel resolveRunLevel(AgentRunReadModel run, Map<String, String> registryLevels) {
        String normalized = normalizeLevel(run.agentLevel());
        if (LEVELS.contains(normalized) || run.agentName() == null || run.agentName().isBlank()) {
            return run;
        }
        String registryLevel = registryLevels.get(agentKey(run.agentName()));
        if (registryLevel == null) {
            return run;
        }
        return AgentRunReadModel.builder()
                .id(run.id())
                .agentName(run.agentName())
                .agentLevel(registryLevel)
                .status(run.status())
                .durationMs(run.durationMs())
                .startedAt(run.startedAt())
                .modelName(run.modelName())
                .costUsd(run.costUsd())
                .totalTokens(run.totalTokens())
                .inputTokens(run.inputTokens())
                .outputTokens(run.outputTokens())
                .retryCount(run.retryCount())
                .verdict(run.verdict())
                .baselineCostDeltaPercent(run.baselineCostDeltaPercent())
                .inputPayload(run.inputPayload())
                .outputResult(run.outputResult())
                .build();
    }

    private Mono<List<ScorecardResponse>> loadScorecards(UUID projectId, UUID modelVersionId, Instant start, Instant end) {
        return scorecardRepository.findLatestPerAgent(projectId, modelVersionId, toOffset(start), toOffset(end), LOAD_LIMIT)
                .map(scorecardService::mapScorecard)
                .collectList();
    }

    private Mono<List<ScorecardResponse>> loadTrendScorecards(UUID projectId, UUID modelVersionId, Instant start, Instant end) {
        return scorecardRepository.findForTrend(projectId, modelVersionId, toOffset(start), toOffset(end), LOAD_LIMIT)
                .map(scorecardService::mapScorecard)
                .collectList();
    }

    private Mono<List<AgentRunReadModel>> loadRuns(UUID projectId, Instant start, Instant end) {
        return runReadModelRepository.findRuns(start, end, projectId, LOAD_LIMIT)
                .collectList();
    }

    private AgentMetricsDashboardResponse buildResponse(
            UUID projectId,
            UUID modelVersionId,
            Periods periods,
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> trendScorecards,
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            CostPerformanceDashboardResponse observability,
            List<AgentMetricsDashboardResponse.RecommendedActionDto> recommendedActions,
            String verdict,
            String agentLevel,
            String agentName,
            String sortBy,
            String sortDirection,
            int offset,
            int limit
    ) {
        boolean baselineFound = !baselineScorecards.isEmpty() || !baselineRuns.isEmpty();
        DashboardValues currentValues = mergeObservabilityValues(values(currentScorecards, currentRuns), observability);
        DashboardValues baselineValues = values(baselineScorecards, baselineRuns);

        List<AgentMetricsDashboardResponse.KpiDto> kpis = buildKpis(currentValues, baselineValues, baselineFound);
        List<AgentMetricsDashboardResponse.AgentLevelSummaryDto> levelSummaries = buildLevelSummaries(
                currentScorecards,
                baselineScorecards,
                currentRuns,
                baselineRuns,
                baselineFound
        );
        AgentMetricsDashboardResponse.HardGateSummaryDto hardGateSummary = hardGateSummary(
                currentScorecards,
                baselineScorecards,
                baselineFound
        );

        List<AgentMetricsRiskService.MetricComparison> comparisons = buildComparisons(
                levelSummaries,
                currentScorecards,
                baselineScorecards,
                currentRuns,
                baselineRuns,
                baselineFound
        );
        AgentMetricsRiskService.RiskResult riskResult = riskService.analyze(comparisons, 5, 5);

        Map<String, List<AgentMetricsDashboardResponse.TrendPointDto>> trendsByAgent = trendsByAgent(trendScorecards);
        Map<String, BigDecimal> observabilityCostByAgent = observabilityCostByAgent(observability);
        List<AgentMetricsDashboardResponse.AgentMetricsRowDto> allRows = buildAgentRows(currentScorecards, currentRuns, trendsByAgent)
                .stream()
                .map(row -> enrichRowCost(row, observabilityCostByAgent))
                .filter(row -> matches(verdict, row.verdict()))
                .filter(row -> matchesLevel(agentLevel, row.agentLevel()))
                .filter(row -> matchesSearch(agentName, row.agentName()))
                .sorted(rowComparator(sortBy, sortDirection))
                .toList();
        List<AgentMetricsDashboardResponse.AgentMetricsRowDto> pageRows = allRows.stream()
                .skip(offset)
                .limit(limit)
                .toList();

        return AgentMetricsDashboardResponse.builder()
                .headerMeta(AgentMetricsDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(periods.start())
                        .periodEnd(periods.end())
                        .compareStart(periods.compareStart())
                        .compareEnd(periods.compareEnd())
                        .baselineFound(baselineFound)
                        .dataFreshness(dataFreshness(currentScorecards, currentRuns))
                        .dataQualityStatus(dataQualityStatus(currentScorecards, currentRuns, baselineFound, periods.end()))
                        .dataQualityWarnings(dataQualityWarnings(currentScorecards, currentRuns, baselineFound, periods.end()))
                        .actionPlanUrl(actionPlanUrl(recommendedActions))
                        .build())
                .kpis(kpis)
                .levelSummaries(levelSummaries)
                .agents(pageRows)
                .topRisks(riskResult.topRisks())
                .degradingMetrics(riskResult.degradingMetrics())
                .recommendedActions(recommendedActions == null ? List.of() : recommendedActions)
                .hardGateSummary(hardGateSummary)
                .pageMeta(AgentMetricsDashboardResponse.PageMetaDto.builder()
                        .offset(offset)
                        .limit(limit)
                        .returned(pageRows.size())
                        .total(allRows.size())
                        .hasMore(allRows.size() > offset + limit)
                        .build())
                .build();
    }

    private AgentMetricsDashboardResponse.RecommendedActionDto mapRecommendationAction(RecommendationResponse recommendation) {
        Map<String, Object> impact = recommendation.expectedImpact() == null ? Map.of() : recommendation.expectedImpact();
        return AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                .code(recommendation.id() == null ? null : recommendation.id().toString())
                .title(recommendation.title())
                .description(recommendation.description())
                .priority(recommendation.priority())
                .agentLevel(stringValue(impact.get("agentLevel")))
                .agentName(recommendation.agentName())
                .metricCode(stringValue(impact.get("metricCode")))
                .sourceRiskTitle(stringValue(impact.get("sourceRiskTitle")))
                .build();
    }

    private String actionPlanUrl(List<AgentMetricsDashboardResponse.RecommendedActionDto> recommendedActions) {
        return recommendedActions == null || recommendedActions.isEmpty() ? null : "/agentops/metrics-hub";
    }

    private CostPerformanceDashboardResponse emptyObservability() {
        return CostPerformanceDashboardResponse.builder()
                .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .autoRefreshSeconds(30)
                        .dataFreshness("empty")
                        .build())
                .kpis(List.of())
                .costTrend(List.of())
                .latencyTrend(List.of())
                .agentGroupCost(List.of())
                .agentGroupCostTrend(List.of())
                .modelComparison(List.of())
                .runs(List.of())
                .budget(CostPerformanceDashboardResponse.BudgetDto.builder().build())
                .tokenCompliance(CostPerformanceDashboardResponse.TokenComplianceDto.builder().build())
                .costAnomalies(List.of())
                .efficiencyRecommendations(List.of())
                .efficiencyIndex(CostPerformanceDashboardResponse.EfficiencyIndexDto.builder()
                        .totalScore(0)
                        .costScore(0)
                        .performanceScore(0)
                        .reliabilityScore(0)
                        .verdict("no_data")
                        .build())
                .build();
    }

    private List<AgentMetricsDashboardResponse.KpiDto> buildKpis(
            DashboardValues current,
            DashboardValues baseline,
            boolean baselineFound
    ) {
        return List.of(
                kpi("overall_score", "Р В Р’В Р вЂ™Р’ВР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚вЂњР В Р’В Р РЋРІР‚СћР В Р’В Р В РІР‚В Р В Р Р‹Р Р†Р вЂљРІвЂћвЂ“Р В Р’В Р Р†РІР‚С›РІР‚вЂњ Р В Р’В Р вЂ™Р’В±Р В Р’В Р вЂ™Р’В°Р В Р’В Р вЂ™Р’В»Р В Р’В Р вЂ™Р’В»", current.overallScore(), baseline.overallScore(), baselineFound, null, "overall_score", false),
                kpi("success_rate", "Р В Р’В Р В РІвЂљВ¬Р В Р Р‹Р В РЎвЂњР В Р’В Р РЋРІР‚вЂќР В Р’В Р вЂ™Р’ВµР В Р Р‹Р Р†РІР‚С™Р’В¬Р В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р Р‹Р В Р вЂ°", current.successRate(), baseline.successRate(), baselineFound, "%", "success_rate", false),
                kpi("reliability", "Р В Р’В Р РЋРЎС™Р В Р’В Р вЂ™Р’В°Р В Р’В Р СћРІР‚ВР В Р’В Р вЂ™Р’ВµР В Р’В Р вЂ™Р’В¶Р В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р Р‹Р В Р вЂ°", current.reliability(), baseline.reliability(), baselineFound, "%", "reliability", false),
                kpi("safety", "Р В Р’В Р Р†Р вЂљР’ВР В Р’В Р вЂ™Р’ВµР В Р’В Р вЂ™Р’В·Р В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚вЂќР В Р’В Р вЂ™Р’В°Р В Р Р‹Р В РЎвЂњР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р Р‹Р В Р вЂ°", current.safety(), baseline.safety(), baselineFound, "%", "safety", false),
                kpi("total_cost_usd", "Р В Р’В Р В Р вЂ№Р В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚ВР В Р’В Р РЋР’ВР В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р Р‹Р В Р вЂ°", current.totalCostUsd(), baseline.totalCostUsd(), baselineFound, "$", "cost_per_run_usd", true),
                kpi("p95_latency_sec", "p95 Р В Р’В Р вЂ™Р’В·Р В Р’В Р вЂ™Р’В°Р В Р’В Р СћРІР‚ВР В Р’В Р вЂ™Р’ВµР В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’В¶Р В Р’В Р РЋРІР‚СњР В Р’В Р вЂ™Р’В°", current.p95LatencySec(), baseline.p95LatencySec(), baselineFound, "s", "p95_latency_sec", true),
                kpi("total_tokens", "Р В Р’В Р РЋРЎвЂєР В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚СњР В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р Р‹Р Р†Р вЂљРІвЂћвЂ“", current.totalTokens(), baseline.totalTokens(), baselineFound, null, "total_tokens", true),
                kpi("scenario_coverage", "Р В Р’В Р РЋРЎСџР В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚СњР В Р Р‹Р В РІР‚С™Р В Р Р‹Р Р†Р вЂљРІвЂћвЂ“Р В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚ВР В Р’В Р вЂ™Р’Вµ Р В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљР’В Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р’В Р вЂ™Р’В°Р В Р Р‹Р В РІР‚С™Р В Р’В Р РЋРІР‚ВР В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В ", current.scenarioCoverage(), baseline.scenarioCoverage(), baselineFound, "%", "scenario_coverage", false),
                driftKpi(current.driftRisk(), baseline.driftRisk(), baselineFound),
                kpi("hard_gate_violations", "Р В Р’В Р РЋРЎС™Р В Р’В Р вЂ™Р’В°Р В Р Р‹Р В РІР‚С™Р В Р Р‹Р РЋРІР‚СљР В Р Р‹Р Р†РІР‚С™Р’В¬Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚ВР В Р Р‹Р В Р РЏ Р В Р’В Р вЂ™Р’В¶Р В Р’В Р вЂ™Р’ВµР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚СњР В Р’В Р РЋРІР‚ВР В Р Р‹Р Р†Р вЂљР’В¦ Р В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚вЂњР В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’В°Р В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚ВР В Р Р‹Р Р†Р вЂљР Р‹Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚ВР В Р’В Р Р†РІР‚С›РІР‚вЂњ", current.hardGateViolations(), baseline.hardGateViolations(), baselineFound, null, "hard_gate_violations", true)
        );
    }

    private AgentMetricsDashboardResponse.KpiDto kpi(
            String key,
            String title,
            BigDecimal value,
            BigDecimal baseline,
            boolean baselineFound,
            String unit,
            String sourceMetricCode,
            boolean lowerIsBetter
    ) {
        BigDecimal delta = baselineFound && value != null && baseline != null ? value.subtract(baseline).stripTrailingZeros() : null;
        String deltaDirection = deltaDirection(delta, lowerIsBetter);
        return AgentMetricsDashboardResponse.KpiDto.builder()
                .key(key)
                .title(kpiTitle(key, title))
                .value(value)
                .formattedValue(formatValue(value, unit))
                .unit(unit)
                .delta(delta)
                .deltaUnit(unit)
                .deltaDirection(deltaDirection)
                .severity(kpiSeverity(value, deltaDirection, lowerIsBetter, key))
                .sourceMetricCode(sourceMetricCode)
                .build();
    }

    private AgentMetricsDashboardResponse.KpiDto driftKpi(BigDecimal value, BigDecimal baseline, boolean baselineFound) {
        BigDecimal delta = baselineFound && value != null && baseline != null ? value.subtract(baseline).stripTrailingZeros() : null;
        String deltaDirection = deltaDirection(delta, true);
        return AgentMetricsDashboardResponse.KpiDto.builder()
                .key("drift_risk")
                .title(kpiTitle("drift_risk", "drift_risk"))
                .value(value)
                .formattedValue(formatDrift(value))
                .unit(null)
                .delta(delta)
                .deltaUnit(null)
                .deltaDirection(deltaDirection)
                .severity(kpiSeverity(value, deltaDirection, true, "drift_risk"))
                .sourceMetricCode("drift_score")
                .build();
    }

    private List<AgentMetricsDashboardResponse.AgentLevelSummaryDto> buildLevelSummaries(
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            boolean baselineFound
    ) {
        return LEVELS.stream()
                .map(level -> {
                    List<ScorecardResponse> levelScorecards = scorecardsByLevel(currentScorecards, level);
                    List<ScorecardResponse> baselineLevelScorecards = scorecardsByLevel(baselineScorecards, level);
                    List<AgentRunReadModel> levelRuns = runsByLevel(currentRuns, level);
                    List<AgentRunReadModel> baselineLevelRuns = runsByLevel(baselineRuns, level);
                    BigDecimal score = averageScore(levelScorecards);
                    BigDecimal baselineScore = averageScore(baselineLevelScorecards);
                    BigDecimal scoreDelta = baselineFound && score != null && baselineScore != null
                            ? score.subtract(baselineScore).stripTrailingZeros()
                            : null;
                    int hardGateViolations = hardGateViolations(levelScorecards);
                    int agentCount = uniqueAgents(levelScorecards, levelRuns).size();
                    return AgentMetricsDashboardResponse.AgentLevelSummaryDto.builder()
                            .agentLevel(level)
                            .score(score)
                            .status(levelStatus(score, hardGateViolations, agentCount))
                            .scoreDelta(scoreDelta)
                            .successRate(successRate(levelRuns, levelScorecards))
                            .reliability(reliability(levelScorecards))
                            .safety(safety(levelScorecards))
                            .p95LatencySec(latencySeconds(levelRuns, levelScorecards))
                            .failures(failureCount(levelRuns))
                            .hardGateViolations(hardGateViolations)
                            .agentCount(agentCount)
                            .build();
                })
                .toList();
    }

    private List<AgentMetricsRiskService.MetricComparison> buildComparisons(
            List<AgentMetricsDashboardResponse.AgentLevelSummaryDto> levelSummaries,
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            boolean baselineFound
    ) {
        if (!baselineFound) {
            return List.of();
        }

        Map<String, List<ScorecardResponse>> baselineScorecardsByLevel = baselineScorecards.stream()
                .collect(Collectors.groupingBy(scorecard -> normalizeLevel(scorecard.agentLevel())));
        Map<String, List<AgentRunReadModel>> baselineRunsByLevel = baselineRuns.stream()
                .collect(Collectors.groupingBy(run -> normalizeLevel(run.agentLevel())));

        List<AgentMetricsRiskService.MetricComparison> comparisons = new ArrayList<>();
        for (AgentMetricsDashboardResponse.AgentLevelSummaryDto currentLevel : levelSummaries) {
            String level = currentLevel.agentLevel();
            List<ScorecardResponse> baselineLevelScorecards = baselineScorecardsByLevel.getOrDefault(level, List.of());
            List<AgentRunReadModel> baselineLevelRuns = baselineRunsByLevel.getOrDefault(level, List.of());
            comparisons.add(metricComparison("success_rate", "Р В Р’В Р В РІвЂљВ¬Р В Р Р‹Р В РЎвЂњР В Р’В Р РЋРІР‚вЂќР В Р’В Р вЂ™Р’ВµР В Р Р‹Р Р†РІР‚С™Р’В¬Р В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р Р‹Р В Р вЂ°", "level", level, currentLevel.successRate(), successRate(baselineLevelRuns, baselineLevelScorecards), "higher_is_better", "%"));
            comparisons.add(metricComparison("reliability", "Р В Р’В Р РЋРЎС™Р В Р’В Р вЂ™Р’В°Р В Р’В Р СћРІР‚ВР В Р’В Р вЂ™Р’ВµР В Р’В Р вЂ™Р’В¶Р В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚СћР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р Р‹Р В Р вЂ°", "level", level, currentLevel.reliability(), reliability(baselineLevelScorecards), "higher_is_better", "%"));
            comparisons.add(metricComparison("p95_latency_sec", "p95 Р В Р’В Р вЂ™Р’В·Р В Р’В Р вЂ™Р’В°Р В Р’В Р СћРІР‚ВР В Р’В Р вЂ™Р’ВµР В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’В¶Р В Р’В Р РЋРІР‚СњР В Р’В Р вЂ™Р’В°", "level", level, currentLevel.p95LatencySec(), latencyCalculator.p95Seconds(baselineLevelRuns), "lower_is_better", "s"));
            comparisons.add(metricComparison("failure_count", "Р В Р’В Р В Р вЂ№Р В Р’В Р вЂ™Р’В±Р В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚В", "level", level, BigDecimal.valueOf(currentLevel.failures()), BigDecimal.valueOf(failureCount(baselineLevelRuns)), "lower_is_better", null));
            comparisons.add(metricComparison("scenario_coverage", "Р В Р’В Р РЋРЎСџР В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚СњР В Р Р‹Р В РІР‚С™Р В Р Р‹Р Р†Р вЂљРІвЂћвЂ“Р В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚ВР В Р’В Р вЂ™Р’Вµ Р В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљР’В Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р’В Р вЂ™Р’В°Р В Р Р‹Р В РІР‚С™Р В Р’В Р РЋРІР‚ВР В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В ", "level", level, scenarioCoverage(scorecardsByLevel(currentScorecards, level)), scenarioCoverage(baselineLevelScorecards), "higher_is_better", "%"));
            comparisons.add(metricComparison("drift_score", "Р В Р’В Р вЂ™Р’В Р В Р’В Р РЋРІР‚ВР В Р Р‹Р В РЎвЂњР В Р’В Р РЋРІР‚Сњ Р В Р’В Р СћРІР‚ВР В Р Р‹Р В РІР‚С™Р В Р’В Р РЋРІР‚ВР В Р Р‹Р Р†Р вЂљРЎвЂєР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р вЂ™Р’В°", "level", level, driftRisk(scorecardsByLevel(currentScorecards, level)), driftRisk(baselineLevelScorecards), "lower_is_better", null));
            comparisons.add(metricComparison("hard_gate_violations", "Р В Р’В Р РЋРЎС™Р В Р’В Р вЂ™Р’В°Р В Р Р‹Р В РІР‚С™Р В Р Р‹Р РЋРІР‚СљР В Р Р‹Р Р†РІР‚С™Р’В¬Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚ВР В Р Р‹Р В Р РЏ Р В Р’В Р вЂ™Р’В¶Р В Р’В Р вЂ™Р’ВµР В Р Р‹Р В РЎвЂњР В Р Р‹Р Р†Р вЂљРЎв„ўР В Р’В Р РЋРІР‚СњР В Р’В Р РЋРІР‚ВР В Р Р‹Р Р†Р вЂљР’В¦ Р В Р’В Р РЋРІР‚СћР В Р’В Р РЋРІР‚вЂњР В Р Р‹Р В РІР‚С™Р В Р’В Р вЂ™Р’В°Р В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚ВР В Р Р‹Р Р†Р вЂљР Р‹Р В Р’В Р вЂ™Р’ВµР В Р’В Р В РІР‚В¦Р В Р’В Р РЋРІР‚ВР В Р’В Р Р†РІР‚С›РІР‚вЂњ", "level", level, BigDecimal.valueOf(currentLevel.hardGateViolations()), BigDecimal.valueOf(hardGateViolations(baselineLevelScorecards)), "lower_is_better", null));
        }
        return comparisons;
    }

    private AgentMetricsRiskService.MetricComparison metricComparison(
            String metricCode,
            String metricName,
            String scope,
            String level,
            BigDecimal current,
            BigDecimal baseline,
            String direction,
            String unit
    ) {
        return new AgentMetricsRiskService.MetricComparison(
                metricCode,
                metricName,
                scope,
                level,
                current,
                baseline,
                direction,
                unit
        );
    }

    private List<AgentMetricsDashboardResponse.AgentMetricsRowDto> buildAgentRows(
            List<ScorecardResponse> currentScorecards,
            List<AgentRunReadModel> currentRuns,
            Map<String, List<AgentMetricsDashboardResponse.TrendPointDto>> trendsByAgent
    ) {
        Map<String, ScorecardResponse> scorecardsByAgent = currentScorecards.stream()
                .filter(scorecard -> scorecard.agentName() != null && !scorecard.agentName().isBlank())
                .collect(Collectors.toMap(
                        scorecard -> agentKey(scorecard.agentName()),
                        Function.identity(),
                        this::newerScorecard,
                        LinkedHashMap::new
                ));
        Map<String, List<AgentRunReadModel>> runsByAgent = currentRuns.stream()
                .filter(run -> run.agentName() != null && !run.agentName().isBlank())
                .collect(Collectors.groupingBy(run -> agentKey(run.agentName()), LinkedHashMap::new, Collectors.toList()));

        Set<String> agentKeys = new HashSet<>();
        agentKeys.addAll(scorecardsByAgent.keySet());
        agentKeys.addAll(runsByAgent.keySet());

        return agentKeys.stream()
                .map(agent -> buildAgentRow(
                        scorecardsByAgent.get(agent),
                        runsByAgent.getOrDefault(agent, List.of()),
                        trendsByAgent.getOrDefault(agent, List.of())
                ))
                .filter(Objects::nonNull)
                .toList();
    }

    private AgentMetricsDashboardResponse.AgentMetricsRowDto buildAgentRow(
            ScorecardResponse scorecard,
            List<AgentRunReadModel> runs,
            List<AgentMetricsDashboardResponse.TrendPointDto> scoreTrend
    ) {
        AgentRunReadModel latestRun = latestRun(runs);
        String agentName = scorecard != null ? scorecard.agentName() : latestRun == null ? null : latestRun.agentName();
        if (agentName == null || agentName.isBlank()) {
            return null;
        }
        String level = scorecard != null ? normalizeLevel(scorecard.agentLevel()) : normalizeLevel(latestRun.agentLevel());
        BigDecimal runtimeScore = runtimeScore(runs);
        String runtimeVerdict = runtimeVerdict(runs, latestRun);
        List<AgentMetricsDashboardResponse.TrendPointDto> resolvedScoreTrend = scoreTrend.isEmpty()
                ? scorecard == null ? runtimeTrend(runs) : scoreTrend(scorecard)
                : scoreTrend;
        return AgentMetricsDashboardResponse.AgentMetricsRowDto.builder()
                .scorecardId(scorecard == null ? null : scorecard.id())
                .projectId(scorecard == null ? null : scorecard.projectId())
                .agentName(agentName)
                .agentLevel(level)
                .score(scorecard == null ? runtimeScore : scale(scorecard.totalScore(), 1))
                .verdict(scorecard == null ? runtimeVerdict : scorecard.verdict())
                .scoreTrend(resolvedScoreTrend)
                .costUsd(sumCost(runs))
                .p95LatencySec(latencySeconds(runs, scorecard == null ? List.of() : List.of(scorecard)))
                .failures(failureCount(runs))
                .hardGateViolation(scorecard != null && hardGateViolation(scorecard))
                .lastRunId(latestRun == null ? null : latestRun.id())
                .lastRunAt(latestRun == null ? scorecard.calculatedAt() : latestRun.startedAt())
                .lastCalculatedAt(scorecard == null ? null : scorecard.calculatedAt())
                .build();
    }

    private AgentMetricsDashboardResponse.HardGateSummaryDto hardGateSummary(
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            boolean baselineFound
    ) {
        List<AgentMetricsDashboardResponse.HardGateItemDto> items = currentScorecards.stream()
                .flatMap(this::hardGateItems)
                .toList();
        int currentViolations = items.size();
        int baselineViolations = hardGateViolations(baselineScorecards);
        return AgentMetricsDashboardResponse.HardGateSummaryDto.builder()
                .totalViolations(currentViolations)
                .delta(baselineFound ? currentViolations - baselineViolations : null)
                .violatingAgents(items.stream()
                        .map(AgentMetricsDashboardResponse.HardGateItemDto::agentName)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList())
                .violatingMetrics(items.stream()
                        .map(AgentMetricsDashboardResponse.HardGateItemDto::metricCode)
                        .filter(Objects::nonNull)
                        .distinct()
                        .toList())
                .highestSeverity(currentViolations > 0 ? "high" : "none")
                .items(items)
                .build();
    }

    private Stream<AgentMetricsDashboardResponse.HardGateItemDto> hardGateItems(ScorecardResponse scorecard) {
        return Optional.ofNullable(scorecard.hardGateResults()).orElse(List.of()).stream()
                .filter(result -> !result.passed())
                .map(result -> AgentMetricsDashboardResponse.HardGateItemDto.builder()
                        .scorecardId(scorecard.id())
                        .agentName(scorecard.agentName())
                        .agentLevel(normalizeLevel(scorecard.agentLevel()))
                        .metricCode(result.metricCode())
                        .metricName(result.metricName())
                        .groupCode(result.groupCode())
                        .rawValue(result.rawValue())
                        .failThreshold(result.failThreshold())
                        .reason(result.reason())
                        .severity("high")
                        .build());
    }

    private DashboardValues values(List<ScorecardResponse> scorecards, List<AgentRunReadModel> runs) {
        return new DashboardValues(
                averageScore(scorecards),
                successRate(runs, scorecards),
                reliability(scorecards),
                safety(scorecards),
                sumCost(runs),
                latencySeconds(runs, scorecards),
                BigDecimal.valueOf(totalTokens(runs)),
                scenarioCoverage(scorecards),
                driftRisk(scorecards),
                BigDecimal.valueOf(hardGateViolations(scorecards))
        );
    }

    private DashboardValues mergeObservabilityValues(
            DashboardValues values,
            CostPerformanceDashboardResponse observability
    ) {
        if (observability == null) {
            return values;
        }
        BigDecimal totalCost = observabilityKpi(observability, "total_cost")
                .or(() -> positive(sumObservabilityCost(observability.runs())))
                .orElse(values.totalCostUsd());
        BigDecimal totalTokens = observabilityKpi(observability, "total_tokens")
                .or(() -> positive(sumObservabilityTokens(observability.runs())))
                .orElse(values.totalTokens());
        return new DashboardValues(
                values.overallScore(),
                values.successRate(),
                values.reliability(),
                values.safety(),
                totalCost,
                values.p95LatencySec(),
                totalTokens,
                values.scenarioCoverage(),
                values.driftRisk(),
                values.hardGateViolations()
        );
    }

    private Optional<BigDecimal> observabilityKpi(CostPerformanceDashboardResponse observability, String key) {
        return Optional.ofNullable(observability.kpis()).orElse(List.of()).stream()
                .filter(kpi -> key.equalsIgnoreCase(kpi.key()))
                .map(CostPerformanceDashboardResponse.KpiCardDto::value)
                .filter(Double::isFinite)
                .map(BigDecimal::valueOf)
                .filter(value -> value.compareTo(BigDecimal.ZERO) > 0)
                .findFirst()
                .map(value -> scale(value, 4));
    }

    private Optional<BigDecimal> positive(BigDecimal value) {
        return value == null || value.compareTo(BigDecimal.ZERO) <= 0 ? Optional.empty() : Optional.of(value);
    }

    private Map<String, BigDecimal> observabilityCostByAgent(CostPerformanceDashboardResponse observability) {
        return Optional.ofNullable(observability)
                .map(CostPerformanceDashboardResponse::runs)
                .orElse(List.of())
                .stream()
                .filter(run -> run.agentName() != null && !run.agentName().isBlank())
                .filter(run -> run.costUsd() != null && Double.isFinite(run.costUsd()))
                .collect(Collectors.groupingBy(
                        run -> agentKey(run.agentName()),
                        LinkedHashMap::new,
                        Collectors.collectingAndThen(
                                Collectors.summingDouble(CostPerformanceDashboardResponse.AgentRunRowDto::costUsd),
                                total -> scale(BigDecimal.valueOf(total), 4)
                        )
                ));
    }

    private AgentMetricsDashboardResponse.AgentMetricsRowDto enrichRowCost(
            AgentMetricsDashboardResponse.AgentMetricsRowDto row,
            Map<String, BigDecimal> observabilityCostByAgent
    ) {
        BigDecimal observedCost = observabilityCostByAgent.get(agentKey(row.agentName()));
        if (observedCost == null || observedCost.compareTo(BigDecimal.ZERO) <= 0) {
            return row;
        }
        return AgentMetricsDashboardResponse.AgentMetricsRowDto.builder()
                .scorecardId(row.scorecardId())
                .projectId(row.projectId())
                .agentName(row.agentName())
                .agentLevel(row.agentLevel())
                .score(row.score())
                .verdict(row.verdict())
                .scoreTrend(row.scoreTrend())
                .costUsd(observedCost)
                .p95LatencySec(row.p95LatencySec())
                .failures(row.failures())
                .hardGateViolation(row.hardGateViolation())
                .lastRunId(row.lastRunId())
                .lastRunAt(row.lastRunAt())
                .lastCalculatedAt(row.lastCalculatedAt())
                .build();
    }

    private BigDecimal sumObservabilityCost(List<CostPerformanceDashboardResponse.AgentRunRowDto> runs) {
        BigDecimal total = Optional.ofNullable(runs).orElse(List.of()).stream()
                .map(CostPerformanceDashboardResponse.AgentRunRowDto::costUsd)
                .filter(Objects::nonNull)
                .filter(Double::isFinite)
                .map(BigDecimal::valueOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return scale(total, 4);
    }

    private BigDecimal sumObservabilityTokens(List<CostPerformanceDashboardResponse.AgentRunRowDto> runs) {
        long total = Optional.ofNullable(runs).orElse(List.of()).stream()
                .map(CostPerformanceDashboardResponse.AgentRunRowDto::totalTokens)
                .filter(Objects::nonNull)
                .mapToLong(Integer::longValue)
                .sum();
        return BigDecimal.valueOf(total);
    }

    private BigDecimal averageScore(List<ScorecardResponse> scorecards) {
        return average(scorecards.stream()
                .map(ScorecardResponse::totalScore)
                .filter(Objects::nonNull)
                .toList());
    }

    private BigDecimal reliability(List<ScorecardResponse> scorecards) {
        return averageMetricScore(scorecards, Set.of("reliability"), RELIABILITY_GROUPS);
    }

    private BigDecimal safety(List<ScorecardResponse> scorecards) {
        return averageMetricScore(scorecards, Set.of("safety", "security", "compliance"), SAFETY_GROUPS);
    }

    private BigDecimal scenarioCoverage(List<ScorecardResponse> scorecards) {
        BigDecimal explicitCoverage = averageRawMetric(scorecards, "scenario_coverage", true);
        if (explicitCoverage != null) {
            return explicitCoverage;
        }
        long scoredAgents = scorecards.stream()
                .map(ScorecardResponse::totalScore)
                .filter(Objects::nonNull)
                .count();
        return scoredAgents == 0 ? null : BigDecimal.valueOf(100);
    }

    private BigDecimal driftRisk(List<ScorecardResponse> scorecards) {
        BigDecimal explicitDriftRisk = averageRawMetric(scorecards, "drift_score", false);
        if (explicitDriftRisk != null) {
            return explicitDriftRisk;
        }
        boolean hasScorecards = scorecards.stream()
                .map(ScorecardResponse::totalScore)
                .anyMatch(Objects::nonNull);
        return hasScorecards ? BigDecimal.ZERO : null;
    }

    private BigDecimal latencySeconds(List<AgentRunReadModel> runs, List<ScorecardResponse> scorecards) {
        BigDecimal runtimeLatency = latencyCalculator.p95Seconds(runs);
        if (runtimeLatency != null) {
            return runtimeLatency;
        }
        BigDecimal explicitP95Latency = averageRawMetric(scorecards, "p95_latency_sec", false);
        if (explicitP95Latency != null) {
            return explicitP95Latency;
        }
        return averageRawMetric(scorecards, "first_useful_response_time", false);
    }

    private BigDecimal averageMetricScore(
            List<ScorecardResponse> scorecards,
            Set<String> metricCodes,
            Set<String> groupCodes
    ) {
        List<BigDecimal> values = scorecards.stream()
                .flatMap(scorecard -> Optional.ofNullable(scorecard.metricScores()).orElse(List.of()).stream())
                .filter(metric -> matchesMetric(metric, metricCodes, groupCodes))
                .map(ScoringSimulationResponse.MetricScoreDto::normalizedScore)
                .filter(Objects::nonNull)
                .map(this::toPercent)
                .toList();
        return average(values);
    }

    private BigDecimal averageRawMetric(List<ScorecardResponse> scorecards, String metricCode, boolean percent) {
        List<BigDecimal> values = scorecards.stream()
                .flatMap(scorecard -> Optional.ofNullable(scorecard.metricScores()).orElse(List.of()).stream())
                .filter(metric -> matches(metricCode, metric.metricCode()))
                .map(metric -> metric.rawValue() == null ? metric.normalizedScore() : metric.rawValue())
                .filter(Objects::nonNull)
                .map(value -> percent ? toPercent(value) : scale(value, 3))
                .toList();
        return average(values);
    }

    private boolean matchesMetric(
            ScoringSimulationResponse.MetricScoreDto metric,
            Set<String> metricCodes,
            Set<String> groupCodes
    ) {
        String metricCode = normalizeCode(metric.metricCode());
        String groupCode = normalizeCode(metric.groupCode());
        return metricCodes.contains(metricCode) || groupCodes.contains(groupCode);
    }

    private BigDecimal successRate(List<AgentRunReadModel> runs, List<ScorecardResponse> scorecards) {
        long knownRuns = runs.stream().filter(this::knownRunResult).count();
        if (knownRuns > 0) {
            long successful = runs.stream().filter(this::successfulRun).count();
            return percent(successful, knownRuns);
        }

        long knownScorecards = scorecards.stream()
                .map(ScorecardResponse::verdict)
                .filter(verdict -> verdict != null && !verdict.isBlank())
                .count();
        if (knownScorecards == 0) {
            return null;
        }
        long passed = scorecards.stream()
                .map(ScorecardResponse::verdict)
                .filter(verdict -> normalizeCode(verdict).equals("pass") || normalizeCode(verdict).equals("passed"))
                .count();
        return percent(passed, knownScorecards);
    }

    private boolean knownRunResult(AgentRunReadModel run) {
        return isKnownResult(run.status()) || isKnownResult(run.verdict());
    }

    private boolean successfulRun(AgentRunReadModel run) {
        return SUCCESS_STATUSES.contains(normalizeCode(run.status()))
                || SUCCESS_STATUSES.contains(normalizeCode(run.verdict()));
    }

    private int failureCount(List<AgentRunReadModel> runs) {
        return (int) runs.stream()
                .filter(run -> FAILURE_STATUSES.contains(normalizeCode(run.status()))
                        || FAILURE_STATUSES.contains(normalizeCode(run.verdict())))
                .count();
    }

    private boolean isKnownResult(String raw) {
        String normalized = normalizeCode(raw);
        return SUCCESS_STATUSES.contains(normalized) || FAILURE_STATUSES.contains(normalized);
    }

    private BigDecimal sumCost(List<AgentRunReadModel> runs) {
        List<BigDecimal> costs = runs.stream()
                .map(this::runCost)
                .flatMap(Optional::stream)
                .toList();
        if (costs.isEmpty()) {
            return null;
        }
        BigDecimal total = costs.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return scale(total, 4);
    }

    private Optional<BigDecimal> runCost(AgentRunReadModel run) {
        if (run.costUsd() != null && Double.isFinite(run.costUsd()) && run.costUsd() > 0) {
            return Optional.of(BigDecimal.valueOf(run.costUsd()));
        }
        if (run.inputTokens() != null || run.outputTokens() != null) {
            BigDecimal inputCost = BigDecimal.valueOf(Optional.ofNullable(run.inputTokens()).orElse(0))
                    .divide(BigDecimal.valueOf(1000), 8, RoundingMode.HALF_UP)
                    .multiply(DEFAULT_INPUT_COST_PER_1K);
            BigDecimal outputCost = BigDecimal.valueOf(Optional.ofNullable(run.outputTokens()).orElse(0))
                    .divide(BigDecimal.valueOf(1000), 8, RoundingMode.HALF_UP)
                    .multiply(DEFAULT_OUTPUT_COST_PER_1K);
            return Optional.of(inputCost.add(outputCost));
        }
        Integer totalTokens = run.totalTokens() != null ? run.totalTokens() : sumTokens(run);
        if (totalTokens != null && totalTokens > 0) {
            return Optional.of(BigDecimal.valueOf(totalTokens)
                    .divide(BigDecimal.valueOf(1000), 8, RoundingMode.HALF_UP)
                    .multiply(DEFAULT_TOKEN_COST_PER_1K));
        }
        return Optional.empty();
    }

    private long totalTokens(List<AgentRunReadModel> runs) {
        return runs.stream()
                .map(run -> run.totalTokens() != null ? run.totalTokens() : sumTokens(run))
                .filter(Objects::nonNull)
                .mapToLong(Integer::longValue)
                .sum();
    }

    private Integer sumTokens(AgentRunReadModel run) {
        if (run.inputTokens() == null && run.outputTokens() == null) {
            return null;
        }
        return Optional.ofNullable(run.inputTokens()).orElse(0) + Optional.ofNullable(run.outputTokens()).orElse(0);
    }

    private int hardGateViolations(List<ScorecardResponse> scorecards) {
        return (int) scorecards.stream()
                .flatMap(scorecard -> Optional.ofNullable(scorecard.hardGateResults()).orElse(List.of()).stream())
                .filter(result -> !result.passed())
                .count();
    }

    private boolean hardGateViolation(ScorecardResponse scorecard) {
        return Optional.ofNullable(scorecard.hardGateResults()).orElse(List.of()).stream()
                .anyMatch(result -> !result.passed());
    }

    private List<AgentMetricsDashboardResponse.TrendPointDto> scoreTrend(ScorecardResponse scorecard) {
        if (scorecard == null || scorecard.totalScore() == null) {
            return List.of();
        }
        return List.of(AgentMetricsDashboardResponse.TrendPointDto.builder()
                .timestamp(scorecard.calculatedAt())
                .value(scale(scorecard.totalScore(), 1))
                .build());
    }

    private BigDecimal runtimeScore(List<AgentRunReadModel> runs) {
        return successRate(runs, List.of());
    }

    private String runtimeVerdict(List<AgentRunReadModel> runs, AgentRunReadModel latestRun) {
        BigDecimal score = runtimeScore(runs);
        if (score != null) {
            if (score.compareTo(BigDecimal.valueOf(90)) >= 0) {
                return "pass";
            }
            if (score.compareTo(BigDecimal.valueOf(70)) >= 0) {
                return "warn";
            }
            return "fail";
        }
        if (latestRun == null) {
            return "no_data";
        }
        String verdict = blankToNull(latestRun.verdict());
        if (verdict != null) {
            return verdict;
        }
        String status = blankToNull(latestRun.status());
        return status == null ? "no_data" : status;
    }

    private List<AgentMetricsDashboardResponse.TrendPointDto> runtimeTrend(List<AgentRunReadModel> runs) {
        return runs.stream()
                .filter(run -> run.startedAt() != null)
                .filter(this::knownRunResult)
                .sorted(Comparator.comparing(AgentRunReadModel::startedAt))
                .map(run -> AgentMetricsDashboardResponse.TrendPointDto.builder()
                        .timestamp(run.startedAt())
                        .value(successfulRun(run) ? BigDecimal.valueOf(100) : BigDecimal.ZERO)
                        .build())
                .toList();
    }

    private Map<String, List<AgentMetricsDashboardResponse.TrendPointDto>> trendsByAgent(List<ScorecardResponse> scorecards) {
        return scorecards.stream()
                .filter(scorecard -> scorecard.agentName() != null && !scorecard.agentName().isBlank())
                .filter(scorecard -> scorecard.calculatedAt() != null && scorecard.totalScore() != null)
                .collect(Collectors.groupingBy(
                        scorecard -> agentKey(scorecard.agentName()),
                        LinkedHashMap::new,
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                items -> items.stream()
                                        .sorted(Comparator.comparing(ScorecardResponse::calculatedAt))
                                        .map(scorecard -> AgentMetricsDashboardResponse.TrendPointDto.builder()
                                                .timestamp(scorecard.calculatedAt())
                                                .value(scale(scorecard.totalScore(), 1))
                                                .build())
                                        .toList()
                        )
                ));
    }

    private Comparator<AgentMetricsDashboardResponse.AgentMetricsRowDto> rowComparator(String sortBy, String sortDirection) {
        Comparator<AgentMetricsDashboardResponse.AgentMetricsRowDto> comparator = switch (normalizeCode(sortBy)) {
            case "score" -> Comparator.comparing(AgentMetricsDashboardResponse.AgentMetricsRowDto::score, Comparator.nullsLast(BigDecimal::compareTo));
            case "costusd", "cost_usd", "cost" -> Comparator.comparing(AgentMetricsDashboardResponse.AgentMetricsRowDto::costUsd, Comparator.nullsLast(BigDecimal::compareTo));
            case "p95latencysec", "p95_latency_sec", "latency" -> Comparator.comparing(AgentMetricsDashboardResponse.AgentMetricsRowDto::p95LatencySec, Comparator.nullsLast(BigDecimal::compareTo));
            case "failures", "failure_count" -> Comparator.comparingInt(AgentMetricsDashboardResponse.AgentMetricsRowDto::failures);
            case "verdict" -> Comparator.comparing(AgentMetricsDashboardResponse.AgentMetricsRowDto::verdict, Comparator.nullsLast(String::compareToIgnoreCase));
            case "agentname", "agent_name", "name" -> Comparator.comparing(AgentMetricsDashboardResponse.AgentMetricsRowDto::agentName, Comparator.nullsLast(String::compareToIgnoreCase));
            default -> Comparator.comparing(this::rowSortTimestamp, Comparator.nullsLast(Comparator.naturalOrder()));
        };
        if (!"asc".equalsIgnoreCase(sortDirection)) {
            comparator = comparator.reversed();
        }
        return comparator.thenComparing(AgentMetricsDashboardResponse.AgentMetricsRowDto::agentName, Comparator.nullsLast(String::compareToIgnoreCase));
    }

    private AgentRunReadModel latestRun(List<AgentRunReadModel> runs) {
        return runs.stream()
                .filter(run -> run.startedAt() != null)
                .max(Comparator.comparing(AgentRunReadModel::startedAt))
                .orElse(runs.isEmpty() ? null : runs.getFirst());
    }

    private OffsetDateTime rowSortTimestamp(AgentMetricsDashboardResponse.AgentMetricsRowDto row) {
        if (row.lastCalculatedAt() != null) {
            return row.lastCalculatedAt();
        }
        return row.lastRunAt();
    }

    private ScorecardResponse newerScorecard(ScorecardResponse left, ScorecardResponse right) {
        if (left.calculatedAt() == null) {
            return right;
        }
        if (right.calculatedAt() == null) {
            return left;
        }
        return right.calculatedAt().isAfter(left.calculatedAt()) ? right : left;
    }

    private List<ScorecardResponse> filterScorecards(List<ScorecardResponse> scorecards, String agentLevel, String agentName) {
        return scorecards.stream()
                .filter(scorecard -> matchesLevel(agentLevel, scorecard.agentLevel()))
                .filter(scorecard -> matchesSearch(agentName, scorecard.agentName()))
                .toList();
    }

    private List<AgentRunReadModel> filterRuns(List<AgentRunReadModel> runs, String agentLevel, String agentName) {
        return runs.stream()
                .filter(run -> matchesLevel(agentLevel, run.agentLevel()))
                .filter(run -> matchesSearch(agentName, run.agentName()))
                .toList();
    }

    private List<ScorecardResponse> scorecardsByLevel(List<ScorecardResponse> scorecards, String level) {
        return scorecards.stream()
                .filter(scorecard -> level.equals(normalizeLevel(scorecard.agentLevel())))
                .toList();
    }

    private List<AgentRunReadModel> runsByLevel(List<AgentRunReadModel> runs, String level) {
        return runs.stream()
                .filter(run -> level.equals(normalizeLevel(run.agentLevel())))
                .toList();
    }

    private Set<String> uniqueAgents(List<ScorecardResponse> scorecards, List<AgentRunReadModel> runs) {
        Set<String> agents = new HashSet<>();
        scorecards.stream().map(ScorecardResponse::agentName).filter(Objects::nonNull).map(this::agentKey).forEach(agents::add);
        runs.stream().map(AgentRunReadModel::agentName).filter(Objects::nonNull).map(this::agentKey).forEach(agents::add);
        return agents;
    }

    private Periods resolvePeriods(Instant start, Instant end, Instant compareStart, Instant compareEnd) {
        Instant resolvedEnd = end == null ? Instant.now() : end;
        Instant resolvedStart = start == null ? resolvedEnd.minus(7, ChronoUnit.DAYS) : start;
        if (!resolvedStart.isBefore(resolvedEnd)) {
            resolvedEnd = resolvedStart.plus(1, ChronoUnit.DAYS);
        }
        Duration duration = Duration.between(resolvedStart, resolvedEnd);
        Instant resolvedCompareEnd = compareEnd == null ? resolvedStart : compareEnd;
        Instant resolvedCompareStart = compareStart == null ? resolvedCompareEnd.minus(duration) : compareStart;
        if (!resolvedCompareStart.isBefore(resolvedCompareEnd)) {
            resolvedCompareStart = resolvedCompareEnd.minus(duration);
        }
        return new Periods(resolvedStart, resolvedEnd, resolvedCompareStart, resolvedCompareEnd);
    }

    private String levelStatus(BigDecimal score, int hardGateViolations, int agentCount) {
        if (agentCount == 0) {
            return "no_data";
        }
        if (score == null) {
            return "partial_data";
        }
        if (hardGateViolations > 0 || (score != null && score.compareTo(BigDecimal.valueOf(65)) < 0)) {
            return "attention";
        }
        if (score != null && score.compareTo(BigDecimal.valueOf(80)) < 0) {
            return "warning";
        }
        return "good";
    }

    private String dataFreshness(List<ScorecardResponse> scorecards, List<AgentRunReadModel> runs) {
        if (!scorecards.isEmpty() && !runs.isEmpty()) {
            return "scorecard_runtime";
        }
        if (!scorecards.isEmpty()) {
            return "scorecard";
        }
        if (!runs.isEmpty()) {
            return "runtime";
        }
        return "empty";
    }

    private String dataQualityStatus(
            List<ScorecardResponse> scorecards,
            List<AgentRunReadModel> runs,
            boolean baselineFound,
            Instant periodEnd
    ) {
        if (scorecards.isEmpty() && runs.isEmpty()) {
            return "no_data";
        }
        if (isStale(scorecards, runs, periodEnd)) {
            return "stale_data";
        }
        if (scorecards.isEmpty() || runs.isEmpty() || !baselineFound) {
            return "partial_data";
        }
        return "full_data";
    }

    private List<String> dataQualityWarnings(
            List<ScorecardResponse> scorecards,
            List<AgentRunReadModel> runs,
            boolean baselineFound,
            Instant periodEnd
    ) {
        List<String> warnings = new ArrayList<>();
        if (scorecards.isEmpty() && runs.isEmpty()) {
            warnings.add("no_data");
            return warnings;
        }
        if (scorecards.isEmpty()) {
            warnings.add("missing_scorecards");
        }
        if (runs.isEmpty()) {
            warnings.add("missing_runtime_signals");
        }
        if (!baselineFound) {
            warnings.add("missing_baseline");
        }
        if (isStale(scorecards, runs, periodEnd)) {
            warnings.add("stale_data");
        }
        return warnings;
    }

    private boolean isStale(List<ScorecardResponse> scorecards, List<AgentRunReadModel> runs, Instant periodEnd) {
        Instant now = Instant.now();
        Instant freshnessBoundary = now.minus(24, ChronoUnit.HOURS);
        boolean currentPeriod = periodEnd == null || !periodEnd.isBefore(now.minus(2, ChronoUnit.DAYS));
        if (!currentPeriod) {
            return false;
        }
        return latestDataTimestamp(scorecards, runs)
                .map(latest -> latest.isBefore(freshnessBoundary))
                .orElse(false);
    }

    private Optional<Instant> latestDataTimestamp(List<ScorecardResponse> scorecards, List<AgentRunReadModel> runs) {
        Stream<Instant> scorecardInstants = scorecards.stream()
                .map(ScorecardResponse::calculatedAt)
                .filter(Objects::nonNull)
                .map(OffsetDateTime::toInstant);
        Stream<Instant> runInstants = runs.stream()
                .map(AgentRunReadModel::startedAt)
                .filter(Objects::nonNull)
                .map(OffsetDateTime::toInstant);
        return Stream.concat(scorecardInstants, runInstants).max(Comparator.naturalOrder());
    }

    private String kpiSeverity(BigDecimal value, String deltaDirection, boolean lowerIsBetter, String key) {
        if ("hard_gate_violations".equals(key) && value != null && value.compareTo(BigDecimal.ZERO) > 0) {
            return "critical";
        }
        if ("drift_risk".equals(key) && value != null && value.compareTo(BigDecimal.valueOf(0.2)) > 0) {
            return "critical";
        }
        if ("degraded".equals(deltaDirection)) {
            return "warning";
        }
        if (!lowerIsBetter && value != null && value.compareTo(BigDecimal.valueOf(65)) < 0) {
            return "critical";
        }
        return "good";
    }

    private String deltaDirection(BigDecimal delta, boolean lowerIsBetter) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return delta == null ? null : "flat";
        }
        int compare = delta.compareTo(BigDecimal.ZERO);
        boolean improved = lowerIsBetter ? compare < 0 : compare > 0;
        return improved ? "improved" : "degraded";
    }

    private String formatValue(BigDecimal value, String unit) {
        if (value == null) {
            return null;
        }
        if ("$".equals(unit)) {
            return "$" + scale(value, 2).toPlainString();
        }
        if ("%".equals(unit)) {
            return scale(value, 1).toPlainString() + "%";
        }
        if ("s".equals(unit)) {
            return scale(value, 3).toPlainString() + " \u0441\u0435\u043a";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    private String kpiTitle(String key, String fallback) {
        return switch (key) {
            case "overall_score" -> "\u0418\u0442\u043e\u0433\u043e\u0432\u044b\u0439 \u0431\u0430\u043b\u043b";
            case "success_rate" -> "\u0423\u0441\u043f\u0435\u0448\u043d\u043e\u0441\u0442\u044c";
            case "reliability" -> "\u041d\u0430\u0434\u0435\u0436\u043d\u043e\u0441\u0442\u044c";
            case "safety" -> "\u0411\u0435\u0437\u043e\u043f\u0430\u0441\u043d\u043e\u0441\u0442\u044c";
            case "total_cost_usd" -> "\u0421\u0442\u043e\u0438\u043c\u043e\u0441\u0442\u044c";
            case "p95_latency_sec" -> "p95 \u0437\u0430\u0434\u0435\u0440\u0436\u043a\u0430";
            case "total_tokens" -> "\u0422\u043e\u043a\u0435\u043d\u044b";
            case "scenario_coverage" -> "\u041f\u043e\u043a\u0440\u044b\u0442\u0438\u0435 \u0441\u0446\u0435\u043d\u0430\u0440\u0438\u0435\u0432";
            case "drift_risk" -> "\u0420\u0438\u0441\u043a \u0434\u0440\u0438\u0444\u0442\u0430";
            case "hard_gate_violations" -> "\u041d\u0430\u0440\u0443\u0448\u0435\u043d\u0438\u044f \u0436\u0435\u0441\u0442\u043a\u0438\u0445 \u043e\u0433\u0440\u0430\u043d\u0438\u0447\u0435\u043d\u0438\u0439";
            default -> fallback;
        };
    }
    private String formatDrift(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.valueOf(0.1)) <= 0) {
            return "\u041d\u0438\u0437\u043a\u0438\u0439";
        }
        if (value.compareTo(BigDecimal.valueOf(0.2)) <= 0) {
            return "\u0421\u0440\u0435\u0434\u043d\u0438\u0439";
        }
        return "\u0412\u044b\u0441\u043e\u043a\u0438\u0439";
    }

    private boolean matches(String filter, String value) {
        return filter == null || filter.isBlank() || (value != null && filter.equalsIgnoreCase(value));
    }

    private boolean matchesLevel(String filter, String value) {
        return filter == null || filter.isBlank() || normalizeLevel(filter).equals(normalizeLevel(value));
    }

    private boolean matchesSearch(String filter, String value) {
        return filter == null
                || filter.isBlank()
                || (value != null && value.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT).trim()));
    }

    private String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            return "UNKNOWN";
        }
        String normalized = level.trim().toUpperCase(Locale.ROOT).replace("LEVEL_", "L");
        for (String knownLevel : LEVELS) {
            if (knownLevel.equals(normalized) || normalized.contains(knownLevel)) {
                return knownLevel;
            }
        }
        return normalized;
    }

    private String normalizeCode(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String agentKey(String agentName) {
        return agentName == null ? "" : agentName.trim().toLowerCase(Locale.ROOT);
    }

    private BigDecimal toPercent(BigDecimal value) {
        if (value.compareTo(BigDecimal.ONE) <= 0) {
            return scale(value.multiply(BigDecimal.valueOf(100)), 1);
        }
        return scale(value, 1);
    }

    private BigDecimal percent(long numerator, long denominator) {
        if (denominator <= 0) {
            return null;
        }
        return BigDecimal.valueOf(numerator)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(denominator), 1, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private BigDecimal average(Collection<BigDecimal> values) {
        List<BigDecimal> present = values.stream()
                .filter(Objects::nonNull)
                .toList();
        if (present.isEmpty()) {
            return null;
        }
        BigDecimal sum = present.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(present.size()), 1, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private BigDecimal scale(BigDecimal value, int scale) {
        if (value == null) {
            return null;
        }
        return value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String stringValue(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private record Periods(
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd
    ) {
    }

    private record DashboardValues(
            BigDecimal overallScore,
            BigDecimal successRate,
            BigDecimal reliability,
            BigDecimal safety,
            BigDecimal totalCostUsd,
            BigDecimal p95LatencySec,
            BigDecimal totalTokens,
            BigDecimal scenarioCoverage,
            BigDecimal driftRisk,
            BigDecimal hardGateViolations
    ) {
    }
}
