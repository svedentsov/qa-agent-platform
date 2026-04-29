package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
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
    private static final List<String> LEVELS = List.of("L6", "L5", "L4", "L3", "L2");
    private static final Set<String> RELIABILITY_GROUPS = Set.of("reliability", "stability", "availability");
    private static final Set<String> SAFETY_GROUPS = Set.of("safety", "security", "compliance");
    private static final Set<String> SUCCESS_STATUSES = Set.of("success", "succeeded", "completed", "done", "ok", "pass", "passed");
    private static final Set<String> FAILURE_STATUSES = Set.of("fail", "failed", "error", "errored", "blocked", "cancelled", "canceled", "timeout", "timed_out");

    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final ScorecardService scorecardService;
    private final AgentMetricsLatencyCalculator latencyCalculator;
    private final AgentMetricsRiskService riskService;
    private final AgentMetricsRecommendationBuilder recommendationBuilder;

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
            int offset,
            int limit
    ) {
        Periods periods = resolvePeriods(start, end, compareStart, compareEnd);
        int resolvedOffset = Math.max(offset, 0);
        int resolvedLimit = Math.max(limit, 1);

        Mono<List<ScorecardResponse>> currentScorecards = loadScorecards(projectId, modelVersionId, periods.start(), periods.end());
        Mono<List<ScorecardResponse>> baselineScorecards = loadScorecards(projectId, modelVersionId, periods.compareStart(), periods.compareEnd());
        Mono<List<AgentRunReadModel>> currentRuns = loadRuns(projectId, periods.start(), periods.end());
        Mono<List<AgentRunReadModel>> baselineRuns = loadRuns(projectId, periods.compareStart(), periods.compareEnd());

        return Mono.zip(currentScorecards, baselineScorecards, currentRuns, baselineRuns)
                .map(tuple -> buildResponse(
                        projectId,
                        modelVersionId,
                        periods,
                        filterScorecards(tuple.getT1(), agentLevel, agentName),
                        filterScorecards(tuple.getT2(), agentLevel, agentName),
                        filterRuns(tuple.getT3(), agentLevel, agentName),
                        filterRuns(tuple.getT4(), agentLevel, agentName),
                        verdict,
                        agentLevel,
                        agentName,
                        resolvedOffset,
                        resolvedLimit
                ));
    }

    private Mono<List<ScorecardResponse>> loadScorecards(UUID projectId, UUID modelVersionId, Instant start, Instant end) {
        return scorecardRepository.findLatestPerAgent(projectId, modelVersionId, toOffset(start), toOffset(end), LOAD_LIMIT)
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
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            String verdict,
            String agentLevel,
            String agentName,
            int offset,
            int limit
    ) {
        boolean baselineFound = !baselineScorecards.isEmpty() || !baselineRuns.isEmpty();
        DashboardValues currentValues = values(currentScorecards, currentRuns);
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
        List<AgentMetricsDashboardResponse.RecommendedActionDto> actions = recommendationBuilder.build(
                riskResult.topRisks(),
                riskResult.degradingMetrics()
        );

        List<AgentMetricsDashboardResponse.AgentMetricsRowDto> allRows = buildAgentRows(currentScorecards, currentRuns)
                .stream()
                .filter(row -> matches(verdict, row.verdict()))
                .filter(row -> matchesLevel(agentLevel, row.agentLevel()))
                .filter(row -> matchesSearch(agentName, row.agentName()))
                .sorted(Comparator
                        .comparing(this::rowSortTimestamp, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(AgentMetricsDashboardResponse.AgentMetricsRowDto::agentName, Comparator.nullsLast(String::compareToIgnoreCase)))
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
                        .build())
                .kpis(kpis)
                .levelSummaries(levelSummaries)
                .agents(pageRows)
                .topRisks(riskResult.topRisks())
                .degradingMetrics(riskResult.degradingMetrics())
                .recommendedActions(actions)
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

    private List<AgentMetricsDashboardResponse.KpiDto> buildKpis(
            DashboardValues current,
            DashboardValues baseline,
            boolean baselineFound
    ) {
        return List.of(
                kpi("overall_score", "Итоговый балл", current.overallScore(), baseline.overallScore(), baselineFound, null, "overall_score", false),
                kpi("success_rate", "Успешность", current.successRate(), baseline.successRate(), baselineFound, "%", "success_rate", false),
                kpi("reliability", "Надежность", current.reliability(), baseline.reliability(), baselineFound, "%", "reliability", false),
                kpi("safety", "Безопасность", current.safety(), baseline.safety(), baselineFound, "%", "safety", false),
                kpi("total_cost_usd", "Стоимость", current.totalCostUsd(), baseline.totalCostUsd(), baselineFound, "$", "cost_per_run_usd", true),
                kpi("p95_latency_sec", "p95 задержка", current.p95LatencySec(), baseline.p95LatencySec(), baselineFound, "s", "p95_latency_sec", true),
                kpi("total_tokens", "Токены", current.totalTokens(), baseline.totalTokens(), baselineFound, null, "total_tokens", true),
                kpi("scenario_coverage", "Покрытие сценариев", current.scenarioCoverage(), baseline.scenarioCoverage(), baselineFound, "%", "scenario_coverage", false),
                driftKpi(current.driftRisk(), baseline.driftRisk(), baselineFound),
                kpi("hard_gate_violations", "Нарушения жестких ограничений", current.hardGateViolations(), baseline.hardGateViolations(), baselineFound, null, "hard_gate_violations", true)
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
                .title(title)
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
                .title("Риск дрифта")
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
                            .p95LatencySec(latencyCalculator.p95Seconds(levelRuns))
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
            comparisons.add(metricComparison("success_rate", "Успешность", "level", level, currentLevel.successRate(), successRate(baselineLevelRuns, baselineLevelScorecards), "higher_is_better", "%"));
            comparisons.add(metricComparison("reliability", "Надежность", "level", level, currentLevel.reliability(), reliability(baselineLevelScorecards), "higher_is_better", "%"));
            comparisons.add(metricComparison("p95_latency_sec", "p95 задержка", "level", level, currentLevel.p95LatencySec(), latencyCalculator.p95Seconds(baselineLevelRuns), "lower_is_better", "s"));
            comparisons.add(metricComparison("failure_count", "Сбои", "level", level, BigDecimal.valueOf(currentLevel.failures()), BigDecimal.valueOf(failureCount(baselineLevelRuns)), "lower_is_better", null));
            comparisons.add(metricComparison("scenario_coverage", "Покрытие сценариев", "level", level, scenarioCoverage(scorecardsByLevel(currentScorecards, level)), scenarioCoverage(baselineLevelScorecards), "higher_is_better", "%"));
            comparisons.add(metricComparison("drift_score", "Риск дрифта", "level", level, driftRisk(scorecardsByLevel(currentScorecards, level)), driftRisk(baselineLevelScorecards), "lower_is_better", null));
            comparisons.add(metricComparison("hard_gate_violations", "Нарушения жестких ограничений", "level", level, BigDecimal.valueOf(currentLevel.hardGateViolations()), BigDecimal.valueOf(hardGateViolations(baselineLevelScorecards)), "lower_is_better", null));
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
            List<AgentRunReadModel> currentRuns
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
                .map(agent -> buildAgentRow(scorecardsByAgent.get(agent), runsByAgent.getOrDefault(agent, List.of())))
                .filter(Objects::nonNull)
                .toList();
    }

    private AgentMetricsDashboardResponse.AgentMetricsRowDto buildAgentRow(
            ScorecardResponse scorecard,
            List<AgentRunReadModel> runs
    ) {
        AgentRunReadModel latestRun = latestRun(runs);
        String agentName = scorecard != null ? scorecard.agentName() : latestRun == null ? null : latestRun.agentName();
        if (agentName == null || agentName.isBlank()) {
            return null;
        }
        String level = scorecard != null ? normalizeLevel(scorecard.agentLevel()) : normalizeLevel(latestRun.agentLevel());
        return AgentMetricsDashboardResponse.AgentMetricsRowDto.builder()
                .scorecardId(scorecard == null ? null : scorecard.id())
                .projectId(scorecard == null ? null : scorecard.projectId())
                .agentName(agentName)
                .agentLevel(level)
                .score(scorecard == null ? null : scale(scorecard.totalScore(), 1))
                .verdict(scorecard == null ? latestRun.verdict() : scorecard.verdict())
                .scoreTrend(scoreTrend(scorecard))
                .costUsd(sumCost(runs))
                .p95LatencySec(latencyCalculator.p95Seconds(runs))
                .failures(failureCount(runs))
                .hardGateViolation(scorecard != null && hardGateViolation(scorecard))
                .lastRunId(latestRun == null ? null : latestRun.id())
                .lastRunAt(latestRun == null ? null : latestRun.startedAt())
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
                latencyCalculator.p95Seconds(runs),
                BigDecimal.valueOf(totalTokens(runs)),
                scenarioCoverage(scorecards),
                driftRisk(scorecards),
                BigDecimal.valueOf(hardGateViolations(scorecards))
        );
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
        return averageRawMetric(scorecards, "scenario_coverage", true);
    }

    private BigDecimal driftRisk(List<ScorecardResponse> scorecards) {
        return averageRawMetric(scorecards, "drift_score", false);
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
        BigDecimal total = runs.stream()
                .map(AgentRunReadModel::costUsd)
                .filter(Objects::nonNull)
                .map(BigDecimal::valueOf)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return scale(total, 4);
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
            return scale(value, 3).toPlainString() + " сек";
        }
        return value.stripTrailingZeros().toPlainString();
    }

    private String formatDrift(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.valueOf(0.1)) <= 0) {
            return "Низкий";
        }
        if (value.compareTo(BigDecimal.valueOf(0.2)) <= 0) {
            return "Средний";
        }
        return "Высокий";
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
