package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.RecommendationResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.TrendsDriftDashboardResponse;
import com.svedentsov.qa.agentops.application.query.TrendsDriftDashboardQuery;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.TrendsDriftAnomalyReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.TrendsDriftAnomalyReadRepository.DriftAnomalyRow;
import com.svedentsov.qa.agentops.domain.scoring.repository.AgentOpsScorecardRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TrendsDriftDashboardService {

    private static final int LOAD_LIMIT = 10_000;
    private static final int DEFAULT_TABLE_LIMIT = 50;
    private static final List<String> LEVELS = List.of("L6", "L5", "L4", "L3", "L2");
    private static final List<String> DEFAULT_METRIC_CODES = List.of(
            "success_rate",
            "reliability",
            "hallucination_risk",
            "policy_compliance",
            "p95_latency_sec",
            "cost_per_run_usd",
            "total_tokens"
    );
    private static final Set<String> SUCCESS_STATUSES = Set.of(
            "success", "succeeded", "completed", "done", "ok", "pass", "passed", "accept", "accepted"
    );
    private static final Set<String> FAILURE_STATUSES = Set.of(
            "fail", "failed", "error", "errored", "blocked", "cancelled", "canceled", "timeout", "timed_out",
            "reject", "rejected"
    );
    private static final Set<String> PERCENT_METRICS = Set.of(
            "success_rate",
            "reliability",
            "hallucination_risk",
            "policy_compliance",
            "tool_error_rate",
            "traceability_completeness",
            "scenario_coverage",
            "drift_score",
            "baseline_drift"
    );
    private static final Set<String> LOWER_IS_BETTER = Set.of(
            "hallucination_risk",
            "p95_latency_sec",
            "cost_per_run_usd",
            "total_tokens",
            "tool_error_rate",
            "drift_score",
            "baseline_drift"
    );
    private static final Set<String> DRIFT_ALIASES = Set.of("drift_score", "baseline_drift");
    private static final Set<String> BORDERLINE_STATUSES = Set.of(
            "warn", "warning", "review", "needs_review", "manual_review", "borderline", "partial"
    );
    private static final Set<String> RECENT_CHANGE_ENTITY_TYPES = Set.of(
            "evaluation_model",
            "evaluation_model_version",
            "metric_definition",
            "metric_threshold",
            "signal_quality_rule",
            "policy"
    );
    private static final DateTimeFormatter PERIOD_DATE_FORMATTER = DateTimeFormatter
            .ofPattern("d MMM yyyy", Locale.forLanguageTag("ru-RU"))
            .withZone(ZoneOffset.UTC);
    private static final Map<String, MetricProfile> METRIC_PROFILES = Map.ofEntries(
            Map.entry("success_rate", new MetricProfile("success_rate", "Доля успешных запусков", "%", "higher_is_better")),
            Map.entry("reliability", new MetricProfile("reliability", "Надежность", "%", "higher_is_better")),
            Map.entry("hallucination_risk", new MetricProfile("hallucination_risk", "Риск галлюцинаций", "%", "lower_is_better")),
            Map.entry("policy_compliance", new MetricProfile("policy_compliance", "Соблюдение политик", "%", "higher_is_better")),
            Map.entry("p95_latency_sec", new MetricProfile("p95_latency_sec", "p95 задержка", "с", "lower_is_better")),
            Map.entry("cost_per_run_usd", new MetricProfile("cost_per_run_usd", "Стоимость запуска", "$", "lower_is_better")),
            Map.entry("total_tokens", new MetricProfile("total_tokens", "Использование токенов", "токены", "lower_is_better")),
            Map.entry("tool_error_rate", new MetricProfile("tool_error_rate", "Ошибки инструментов", "%", "lower_is_better")),
            Map.entry("traceability_completeness", new MetricProfile("traceability_completeness", "Полнота трассируемости", "%", "higher_is_better")),
            Map.entry("scenario_coverage", new MetricProfile("scenario_coverage", "Покрытие сценариев", "%", "higher_is_better")),
            Map.entry("drift_score", new MetricProfile("drift_score", "Дрейф от базовой линии", "%", "lower_is_better")),
            Map.entry("baseline_drift", new MetricProfile("baseline_drift", "Дрейф от базовой линии", "%", "lower_is_better"))
    );

    private final AgentOpsScorecardRepository scorecardRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final ScorecardService scorecardService;
    private final AgentMetricsScenarioCoverageService coverageService;
    private final AgentMetricsDriftRiskService driftRiskService;
    private final AgentOpsRecommendationService recommendationService;
    private final TrendsDriftAnomalyReadRepository anomalyReadRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsAuditService auditService;
    private volatile Map<String, MetricProfile> catalogMetricProfiles = Map.of();

    public Mono<TrendsDriftDashboardResponse> getDashboard(TrendsDriftDashboardQuery query) {
        return metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                .collectList()
                .flatMap(metricDefinitions -> {
                    refreshMetricProfiles(metricDefinitions);
                    TrendsDriftDashboardQuery normalizedQuery = normalizeQuery(query);
                    Periods periods = resolvePeriods(normalizedQuery);
                    List<String> metricCodes = resolveMetricCodes(normalizedQuery.metricCodes());
                    String[] metricCodeArray = repositoryMetricCodes(metricCodes);

                    Mono<List<ScorecardResponse>> currentScorecards = loadScorecards(
                            normalizedQuery.projectId(),
                            normalizedQuery.modelVersionId(),
                            periods.start(),
                            periods.end()
                    );
                    Mono<List<ScorecardResponse>> baselineScorecards = loadScorecards(
                            normalizedQuery.projectId(),
                            normalizedQuery.modelVersionId(),
                            periods.compareStart(),
                            periods.compareEnd()
                    );
                    Mono<List<AgentRunReadModel>> currentRuns = loadRuns(normalizedQuery.projectId(), periods.start(), periods.end());
                    Mono<List<AgentRunReadModel>> baselineRuns = loadRuns(normalizedQuery.projectId(), periods.compareStart(), periods.compareEnd());
                    Mono<List<AgentOpsMetricResult>> currentMetricResults = metricCodeArray.length == 0
                            ? Mono.just(List.of())
                            : metricResultRepository.findForTrendsDrift(
                                    metricCodeArray,
                                    normalizedQuery.projectId(),
                                    normalizedQuery.modelVersionId(),
                                    blankToNull(normalizedQuery.agentName()),
                                    toOffset(periods.start()),
                                    toOffset(periods.end()),
                                    LOAD_LIMIT
                            ).collectList();
                    Mono<List<AgentOpsMetricResult>> baselineMetricResults = metricCodeArray.length == 0
                            ? Mono.just(List.of())
                            : metricResultRepository.findForTrendsDrift(
                                    metricCodeArray,
                                    normalizedQuery.projectId(),
                                    normalizedQuery.modelVersionId(),
                                    blankToNull(normalizedQuery.agentName()),
                                    toOffset(periods.compareStart()),
                                    toOffset(periods.compareEnd()),
                                    LOAD_LIMIT
                            ).collectList();
                    Mono<CoveragePair> coverage = Mono.zip(
                                    coverageService.calculate(normalizedQuery.projectId(), normalizedQuery.modelVersionId(), periods.start(), periods.end()),
                                    coverageService.calculate(normalizedQuery.projectId(), normalizedQuery.modelVersionId(), periods.compareStart(), periods.compareEnd())
                            )
                            .map(tuple -> new CoveragePair(tuple.getT1(), tuple.getT2()));
                    Mono<List<RecommendationResponse>> recommendations = recommendationService
                            .getRecommendations(normalizedQuery.projectId(), blankToNull(normalizedQuery.agentName()), null, 100)
                            .collectList();
                    Mono<List<AgentOpsAuditEventResponse>> recentAuditEvents = auditService
                            .getRecentProjectEvents(
                                    normalizedQuery.projectId(),
                                    toOffset(periods.compareStart()),
                                    toOffset(periods.end()),
                                    100
                            )
                            .collectList();
                    Mono<List<DriftAnomalyRow>> anomalyRows = metricCodeArray.length == 0
                            ? Mono.just(List.of())
                            : anomalyReadRepository.findRelevantAnomalies(
                                    normalizedQuery.projectId(),
                                    normalizedQuery.modelVersionId(),
                                    blankToNull(normalizedQuery.agentName()),
                                    metricCodeArray,
                                    toOffset(periods.start()),
                                    toOffset(periods.end()),
                                    LOAD_LIMIT
                            ).collectList();

                    return Mono.zip(
                                    Mono.zip(
                                            currentScorecards,
                                            baselineScorecards,
                                            currentRuns,
                                            baselineRuns,
                                            currentMetricResults,
                                            baselineMetricResults,
                                            coverage,
                                            recommendations
                                    ),
                                    anomalyRows,
                                    recentAuditEvents
                            )
                            .map(tuple -> {
                                var dashboardData = tuple.getT1();
                                return buildDashboard(
                                        normalizedQuery,
                                        periods,
                                        metricCodes,
                                        filterScorecards(dashboardData.getT1(), normalizedQuery),
                                        filterScorecards(dashboardData.getT2(), normalizedQuery),
                                        filterRuns(dashboardData.getT3(), normalizedQuery),
                                        filterRuns(dashboardData.getT4(), normalizedQuery),
                                        dashboardData.getT5(),
                                        dashboardData.getT6(),
                                        dashboardData.getT7(),
                                        dashboardData.getT8(),
                                        tuple.getT3(),
                                        tuple.getT2()
                                );
                            });
                });
    }

    private TrendsDriftDashboardResponse buildDashboard(
            TrendsDriftDashboardQuery query,
            Periods periods,
            List<String> metricCodes,
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            List<AgentOpsMetricResult> currentMetricResults,
            List<AgentOpsMetricResult> baselineMetricResults,
            CoveragePair coverage,
            List<RecommendationResponse> storedRecommendations,
            List<AgentOpsAuditEventResponse> recentAuditEvents,
            List<DriftAnomalyRow> anomalyRows
    ) {
        Map<String, AgentContext> contexts = agentContexts(
                currentScorecards,
                baselineScorecards,
                currentRuns,
                baselineRuns,
                currentMetricResults,
                baselineMetricResults
        );
        List<MetricSample> currentSamples = samples(
                metricCodes,
                currentScorecards,
                currentRuns,
                currentMetricResults,
                coverage.current(),
                currentScorecards,
                baselineScorecards,
                contexts
        );
        List<MetricSample> baselineSamples = samples(
                metricCodes,
                baselineScorecards,
                baselineRuns,
                baselineMetricResults,
                coverage.baseline(),
                baselineScorecards,
                List.of(),
                contexts
        );
        currentSamples = filterSamples(currentSamples, query);
        baselineSamples = filterSamples(baselineSamples, query);
        BucketPeriods bucketPeriods = resolveBucketPeriods(periods, query.interval(), currentSamples);
        List<MetricSample> driftCurrentSamples = samplesInWindow(
                currentSamples,
                toOffset(bucketPeriods.currentBucketStart()),
                toOffset(bucketPeriods.currentBucketEnd())
        );
        if (driftCurrentSamples.isEmpty() && !currentSamples.isEmpty()) {
            driftCurrentSamples = currentSamples;
        }

        boolean baselineFound = !baselineSamples.isEmpty() || !baselineScorecards.isEmpty() || !baselineRuns.isEmpty();
        List<TrendsDriftDashboardResponse.KpiDto> kpis = buildKpis(metricCodes, currentSamples, baselineSamples, baselineFound, periods);
        List<TrendsDriftDashboardResponse.MetricTrendDto> trends = buildMetricTrends(
                metricCodes,
                currentSamples,
                baselineSamples,
                query.interval()
        );
        TrendsDriftDashboardResponse.DriftHeatmapDto heatmap = buildHeatmap(
                metricCodes,
                driftCurrentSamples,
                baselineSamples,
                contexts,
                query
        );
        Periods selectedPeriods = new Periods(
                firstNonNull(bucketPeriods.currentBucketStart(), periods.start()),
                firstNonNull(bucketPeriods.currentBucketEnd(), periods.end()),
                periods.compareStart(),
                periods.compareEnd()
        );
        List<TrendsDriftDashboardResponse.RegressionAnomalyRowDto> allRegressions = regressionRows(
                heatmap,
                currentRuns,
                selectedPeriods,
                anomalyRows
        );
        List<TrendsDriftDashboardResponse.RegressionAnomalyRowDto> filteredRegressions = allRegressions.stream()
                .filter(row -> matches(query.severity(), row.severity()))
                .filter(row -> matches(query.status(), row.status()))
                .sorted(regressionComparator(query.sortBy(), query.sortDirection()))
                .toList();
        int offset = Math.max(query.offset(), 0);
        int limit = Math.max(query.limit(), 1);
        List<TrendsDriftDashboardResponse.RegressionAnomalyRowDto> pageRegressions = filteredRegressions.stream()
                .skip(offset)
                .limit(limit)
                .toList();
        TrendsDriftDashboardResponse.SelectedDriftDto selectedDrift = selectedDrift(
                query,
                periods,
                heatmap,
                allRegressions,
                currentScorecards,
                baselineScorecards,
                currentRuns,
                baselineRuns,
                storedRecommendations,
                recentAuditEvents,
                anomalyRows
        );
        TrendsDriftDashboardResponse.DataQualityDto dataQuality = dataQuality(
                currentSamples,
                baselineSamples,
                baselineFound
        );

        return TrendsDriftDashboardResponse.builder()
                .headerMeta(TrendsDriftDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .projectId(query.projectId())
                        .modelVersionId(query.modelVersionId())
                        .periodStart(periods.start())
                        .periodEnd(periods.end())
                        .compareStart(periods.compareStart())
                        .compareEnd(periods.compareEnd())
                        .currentBucketStart(bucketPeriods.currentBucketStart())
                        .currentBucketEnd(bucketPeriods.currentBucketEnd())
                        .baselineWindowStart(bucketPeriods.baselineWindowStart())
                        .baselineWindowEnd(bucketPeriods.baselineWindowEnd())
                        .baselineFound(baselineFound)
                        .dataFreshness(dataFreshness(currentSamples))
                        .dataQualityStatus(dataQuality.status())
                        .dataQualityWarnings(dataQuality.warnings())
                        .selectedMetricCode(selectedDrift == null ? normalizeCode(query.selectedMetricCode()) : selectedDrift.metricCode())
                        .selectedAgentName(selectedDrift == null ? blankToNull(query.selectedAgentName()) : selectedDrift.agentName())
                        .build())
                .filters(filters(query, periods, metricCodes, contexts))
                .kpis(kpis)
                .metricTrends(trends)
                .driftHeatmap(heatmap)
                .regressions(pageRegressions)
                .selectedDrift(selectedDrift)
                .dataQuality(dataQuality)
                .pageMeta(TrendsDriftDashboardResponse.PageMetaDto.builder()
                        .offset(offset)
                        .limit(limit)
                        .returned(pageRegressions.size())
                        .total(filteredRegressions.size())
                        .hasMore(filteredRegressions.size() > offset + limit)
                        .build())
                .build();
    }

    private Mono<List<ScorecardResponse>> loadScorecards(UUID projectId, UUID modelVersionId, Instant start, Instant end) {
        return scorecardRepository.findForTrend(projectId, modelVersionId, toOffset(start), toOffset(end), LOAD_LIMIT)
                .map(scorecardService::mapScorecard)
                .collectList();
    }

    private Mono<List<AgentRunReadModel>> loadRuns(UUID projectId, Instant start, Instant end) {
        return runReadModelRepository.findRuns(start, end, projectId, LOAD_LIMIT)
                .collectList();
    }

    private List<ScorecardResponse> filterScorecards(List<ScorecardResponse> scorecards, TrendsDriftDashboardQuery query) {
        return Optional.ofNullable(scorecards).orElse(List.of()).stream()
                .filter(scorecard -> matchesSearch(query.agentName(), scorecard.agentName()))
                .filter(scorecard -> matchesLevel(query.agentLevel(), scorecard.agentLevel()))
                .toList();
    }

    private List<AgentRunReadModel> filterRuns(List<AgentRunReadModel> runs, TrendsDriftDashboardQuery query) {
        return Optional.ofNullable(runs).orElse(List.of()).stream()
                .filter(run -> matchesSearch(query.agentName(), run.agentName()))
                .filter(run -> matchesLevel(query.agentLevel(), run.agentLevel()))
                .toList();
    }

    private List<MetricSample> samples(
            List<String> metricCodes,
            List<ScorecardResponse> scorecards,
            List<AgentRunReadModel> runs,
            List<AgentOpsMetricResult> metricResults,
            AgentMetricsScenarioCoverageService.CoverageSnapshot coverage,
            List<ScorecardResponse> driftCurrentScorecards,
            List<ScorecardResponse> driftBaselineScorecards,
            Map<String, AgentContext> contexts
    ) {
        Set<String> requested = new LinkedHashSet<>(metricCodes);
        List<MetricSample> samples = new ArrayList<>();
        samples.addAll(runtimeSamples(requested, runs, contexts));
        samples.addAll(metricResultSamples(requested, metricResults, contexts));
        samples.addAll(scorecardMetricSamples(requested, scorecards, contexts));
        samples.addAll(coverageSamples(requested, coverage, contexts));
        samples.addAll(driftSamples(requested, driftCurrentScorecards, driftBaselineScorecards, contexts, samples));
        return samples;
    }

    private List<MetricSample> runtimeSamples(
            Set<String> requested,
            List<AgentRunReadModel> runs,
            Map<String, AgentContext> contexts
    ) {
        List<MetricSample> samples = new ArrayList<>();
        for (AgentRunReadModel run : Optional.ofNullable(runs).orElse(List.of())) {
            if (run == null || run.startedAt() == null || run.agentName() == null || run.agentName().isBlank()) {
                continue;
            }
            AgentContext context = contextFor(run.agentName(), contexts);
            if (requested.contains("success_rate")) {
                statusRatio(run).ifPresent(value -> samples.add(sample("success_rate", run.agentName(), context.agentLevel(), value, run.startedAt(), "runtime")));
            }
            if (requested.contains("reliability")) {
                reliabilityValue(run).ifPresent(value -> samples.add(sample("reliability", run.agentName(), context.agentLevel(), value, run.startedAt(), "runtime")));
            }
            if (requested.contains("p95_latency_sec") && run.durationMs() != null && run.durationMs() >= 0) {
                samples.add(sample(
                        "p95_latency_sec",
                        run.agentName(),
                        context.agentLevel(),
                        BigDecimal.valueOf(run.durationMs()).divide(BigDecimal.valueOf(1000), 4, RoundingMode.HALF_UP),
                        run.startedAt(),
                        "runtime"
                ));
            }
            if (requested.contains("cost_per_run_usd") && run.costUsd() != null) {
                samples.add(sample("cost_per_run_usd", run.agentName(), context.agentLevel(), BigDecimal.valueOf(run.costUsd()), run.startedAt(), "runtime"));
            }
            if (requested.contains("total_tokens") && run.totalTokens() != null) {
                samples.add(sample("total_tokens", run.agentName(), context.agentLevel(), BigDecimal.valueOf(run.totalTokens()), run.startedAt(), "runtime"));
            }
        }
        return samples;
    }

    private List<MetricSample> metricResultSamples(
            Set<String> requested,
            List<AgentOpsMetricResult> metricResults,
            Map<String, AgentContext> contexts
    ) {
        return Optional.ofNullable(metricResults).orElse(List.of()).stream()
                .filter(result -> result.getAgentName() != null && !result.getAgentName().isBlank())
                .map(result -> {
                    String metricCode = requestedMetricCode(normalizeCode(result.getMetricCode()), requested);
                    if (metricCode == null) {
                        return null;
                    }
                    AgentContext context = contextFor(result.getAgentName(), contexts);
                    BigDecimal value = firstNonNull(result.getRawValue(), result.getNormalizedScore());
                    return new MetricSample(
                            metricCode,
                            firstNonBlank(result.getMetricName(), profile(metricCode).metricName()),
                            result.getAgentName(),
                            context.agentLevel(),
                            normalizeMetricValue(metricCode, value),
                            firstNonNull(result.getCalculatedAt(), result.getPeriodEnd(), result.getPeriodStart()),
                            "metric_result"
                    );
                })
                .filter(Objects::nonNull)
                .filter(sample -> sample.value() != null && sample.timestamp() != null)
                .toList();
    }

    private List<MetricSample> scorecardMetricSamples(
            Set<String> requested,
            List<ScorecardResponse> scorecards,
            Map<String, AgentContext> contexts
    ) {
        List<MetricSample> samples = new ArrayList<>();
        for (ScorecardResponse scorecard : Optional.ofNullable(scorecards).orElse(List.of())) {
            if (scorecard == null || scorecard.agentName() == null || scorecard.agentName().isBlank()) {
                continue;
            }
            AgentContext context = contextFor(scorecard.agentName(), contexts);
            OffsetDateTime timestamp = firstNonNull(scorecard.calculatedAt(), scorecard.periodEnd(), scorecard.periodStart());
            for (ScoringSimulationResponse.MetricScoreDto metric : Optional.ofNullable(scorecard.metricScores()).orElse(List.of())) {
                String metricCode = requestedMetricCode(normalizeCode(metric.metricCode()), requested);
                if (metricCode == null) {
                    continue;
                }
                BigDecimal value = normalizeMetricValue(metricCode, firstNonNull(metric.rawValue(), metric.normalizedScore()));
                if (value == null || timestamp == null) {
                    continue;
                }
                samples.add(new MetricSample(
                        metricCode,
                        firstNonBlank(metric.metricName(), profile(metricCode).metricName()),
                        scorecard.agentName(),
                        firstNonBlank(normalizeLevel(scorecard.agentLevel()), context.agentLevel()),
                        value,
                        timestamp,
                        "scorecard"
                ));
            }
        }
        return samples;
    }

    private List<MetricSample> coverageSamples(
            Set<String> requested,
            AgentMetricsScenarioCoverageService.CoverageSnapshot coverage,
            Map<String, AgentContext> contexts
    ) {
        if (!requested.contains("scenario_coverage") || coverage == null || !coverage.hasCoverageData()) {
            return List.of();
        }
        List<MetricSample> samples = new ArrayList<>();
        for (AgentMetricsScenarioCoverageService.RunCoverage runCoverage : Optional.ofNullable(coverage.runCoverages()).orElse(List.of())) {
            if (runCoverage == null || runCoverage.coveragePercent() == null || runCoverage.measuredAt() == null) {
                continue;
            }
            AgentContext context = contexts.get(agentKey(runCoverage.agentName()));
            String agentName = firstNonBlank(runCoverage.agentName(), context == null ? null : context.agentName());
            if (agentName != null) {
                samples.add(sample(
                        "scenario_coverage",
                        agentName,
                        firstNonBlank(normalizeLevel(runCoverage.agentLevel()), context == null ? null : context.agentLevel()),
                        runCoverage.coveragePercent(),
                        runCoverage.measuredAt(),
                        "coverage"
                ));
            }
        }
        return samples;
    }

    private List<MetricSample> driftSamples(
            Set<String> requested,
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            Map<String, AgentContext> contexts,
            List<MetricSample> existingSamples
    ) {
        List<String> requestedDriftCodes = requested.stream()
                .filter(DRIFT_ALIASES::contains)
                .toList();
        if (requestedDriftCodes.isEmpty()) {
            return List.of();
        }
        Map<String, List<ScorecardResponse>> currentByAgent = currentScorecards.stream()
                .filter(scorecard -> scorecard.agentName() != null && !scorecard.agentName().isBlank())
                .collect(Collectors.groupingBy(scorecard -> agentKey(scorecard.agentName()), LinkedHashMap::new, Collectors.toList()));
        Map<String, List<ScorecardResponse>> baselineByAgent = baselineScorecards.stream()
                .filter(scorecard -> scorecard.agentName() != null && !scorecard.agentName().isBlank())
                .collect(Collectors.groupingBy(scorecard -> agentKey(scorecard.agentName()), LinkedHashMap::new, Collectors.toList()));

        List<MetricSample> samples = currentByAgent.entrySet().stream()
                .map(entry -> {
                    BigDecimal value = driftRiskService.driftRisk(entry.getValue(), baselineByAgent.getOrDefault(entry.getKey(), List.of()));
                    AgentContext context = contexts.get(entry.getKey());
                    OffsetDateTime at = latestScorecardTimestamp(entry.getValue());
                    if (value == null || context == null || at == null) {
                        return List.<MetricSample>of();
                    }
                    return requestedDriftCodes.stream()
                            .filter(metricCode -> !hasSample(existingSamples, metricCode, entry.getKey()))
                            .map(metricCode -> sample(metricCode, context.agentName(), context.agentLevel(), value, at, "derived_drift"))
                            .toList();
                })
                .flatMap(Collection::stream)
                .filter(Objects::nonNull)
                .toList();
        return samples;
    }

    private List<MetricSample> filterSamples(List<MetricSample> samples, TrendsDriftDashboardQuery query) {
        return Optional.ofNullable(samples).orElse(List.of()).stream()
                .filter(sample -> matchesSearch(query.agentName(), sample.agentName()))
                .filter(sample -> matchesLevel(query.agentLevel(), sample.agentLevel()))
                .toList();
    }

    private List<TrendsDriftDashboardResponse.KpiDto> buildKpis(
            List<String> metricCodes,
            List<MetricSample> currentSamples,
            List<MetricSample> baselineSamples,
            boolean baselineFound,
            Periods periods
    ) {
        List<String> kpiCodes = Optional.ofNullable(metricCodes).orElse(List.of()).stream()
                .filter(Objects::nonNull)
                .filter(metricCode -> !metricCode.isBlank())
                .distinct()
                .toList();
        return kpiCodes.stream()
                .map(metricCode -> {
                    MetricProfile profile = profile(metricCode);
                    SampleStats current = stats(metricCode, samplesForMetric(currentSamples, metricCode));
                    SampleStats baseline = stats(metricCode, samplesForMetric(baselineSamples, metricCode));
                    String sourceType = dominantSourceType(samplesForMetric(currentSamples, metricCode));
                    BigDecimal value = current.value();
                    BigDecimal baselineValue = baseline.value();
                    BigDecimal delta = baselineFound && value != null && baselineValue != null
                            ? value.subtract(baselineValue).stripTrailingZeros()
                            : null;
                    BigDecimal zScore = current.zScoreAgainst(baseline);
                    BigDecimal relativeDelta = relativeDelta(delta, baselineValue);
                    SeverityExplanation explanation = explainSeverity(metricCode, value, baselineValue, relativeDelta, zScore);
                    String deltaDirection = deltaDirection(metricCode, value, baselineValue);
                    String severity = delta == null
                            ? (value == null ? "no_data" : "good")
                            : explanation.severity();
                    return TrendsDriftDashboardResponse.KpiDto.builder()
                            .key(metricCode)
                            .title(profile.metricName())
                            .value(roundValue(metricCode, value))
                            .formattedValue(formatValue(metricCode, value))
                            .unit(profile.unit())
                            .delta(roundDelta(delta))
                            .formattedDelta(formatDelta(metricCode, delta))
                            .deltaUnit(profile.unit())
                            .deltaDirection(deltaDirection)
                            .severity(severity)
                            .sourceMetricCode(metricCode)
                            .sourceType(sourceType)
                            .currentSampleCount(current.sampleCount())
                            .baselineSampleCount(baseline.sampleCount())
                            .currentStdDev(current.stdDev())
                            .baselineStdDev(baseline.stdDev())
                            .severityReason(explanation.reason())
                            .periodLabel(periodLabel(periods.start(), periods.end()))
                            .comparePeriodLabel(periodLabel(periods.compareStart(), periods.compareEnd()))
                            .build();
                })
                .toList();
    }

    private List<TrendsDriftDashboardResponse.MetricTrendDto> buildMetricTrends(
            List<String> metricCodes,
            List<MetricSample> currentSamples,
            List<MetricSample> baselineSamples,
            String interval
    ) {
        boolean hourly = "hour".equalsIgnoreCase(interval);
        return metricCodes.stream()
                .map(metricCode -> {
                    MetricProfile profile = profile(metricCode);
                    Map<OffsetDateTime, List<MetricSample>> currentByBucket = samplesForMetric(currentSamples, metricCode).stream()
                            .collect(Collectors.groupingBy(sample -> bucket(sample.timestamp(), hourly), LinkedHashMap::new, Collectors.toList()));
                    BigDecimal baselineValue = stats(metricCode, samplesForMetric(baselineSamples, metricCode)).value();
                    List<TrendsDriftDashboardResponse.TrendPointDto> points = currentByBucket.entrySet().stream()
                            .sorted(Map.Entry.comparingByKey())
                            .map(entry -> {
                                SampleStats pointStats = stats(metricCode, entry.getValue());
                                BigDecimal value = pointStats.value();
                                BigDecimal delta = value == null || baselineValue == null
                                        ? null
                                        : value.subtract(baselineValue).stripTrailingZeros();
                                String pointSeverity = severity(metricCode, value, baselineValue, null);
                                return TrendsDriftDashboardResponse.TrendPointDto.builder()
                                        .timestamp(entry.getKey())
                                        .value(roundValue(metricCode, value))
                                        .formattedValue(formatValue(metricCode, value))
                                        .baselineValue(roundValue(metricCode, baselineValue))
                                        .formattedBaselineValue(formatValue(metricCode, baselineValue))
                                        .severity(pointSeverity)
                                        .sampleCount(pointStats.sampleCount())
                                        .delta(roundDelta(delta))
                                        .formattedDelta(formatDelta(metricCode, delta))
                                        .deltaDirection(deltaDirection(metricCode, value, baselineValue))
                                        .build();
                            })
                            .toList();
                    return TrendsDriftDashboardResponse.MetricTrendDto.builder()
                            .metricCode(metricCode)
                            .metricName(profile.metricName())
                            .unit(profile.unit())
                            .direction(profile.direction())
                            .points(points)
                            .build();
                })
                .toList();
    }

    private TrendsDriftDashboardResponse.DriftHeatmapDto buildHeatmap(
            List<String> metricCodes,
            List<MetricSample> currentSamples,
            List<MetricSample> baselineSamples,
            Map<String, AgentContext> contexts,
            TrendsDriftDashboardQuery query
    ) {
        LinkedHashSet<String> agentKeys = new LinkedHashSet<>();
        currentSamples.stream().map(sample -> agentKey(sample.agentName())).filter(key -> !key.isBlank()).forEach(agentKeys::add);
        baselineSamples.stream().map(sample -> agentKey(sample.agentName())).filter(key -> !key.isBlank()).forEach(agentKeys::add);
        contexts.keySet().forEach(agentKeys::add);
        if (agentKeys.isEmpty() && blankToNull(query.agentName()) != null) {
            agentKeys.add(agentKey(query.agentName()));
        }

        Map<MetricAgentKey, List<MetricSample>> currentByMetricAgent = currentSamples.stream()
                .collect(Collectors.groupingBy(sample -> new MetricAgentKey(sample.metricCode(), agentKey(sample.agentName())), LinkedHashMap::new, Collectors.toList()));
        Map<MetricAgentKey, List<MetricSample>> baselineByMetricAgent = baselineSamples.stream()
                .collect(Collectors.groupingBy(sample -> new MetricAgentKey(sample.metricCode(), agentKey(sample.agentName())), LinkedHashMap::new, Collectors.toList()));

        List<TrendsDriftDashboardResponse.DriftHeatmapRowDto> rows = agentKeys.stream()
                .map(key -> contexts.getOrDefault(key, new AgentContext(key, key, null)))
                .filter(context -> matchesSearch(query.agentName(), context.agentName()))
                .filter(context -> matchesLevel(query.agentLevel(), context.agentLevel()))
                .map(context -> {
                    List<TrendsDriftDashboardResponse.DriftHeatmapCellDto> cells = metricCodes.stream()
                            .map(metricCode -> buildHeatmapCell(
                                    metricCode,
                                    context,
                                    currentByMetricAgent.getOrDefault(new MetricAgentKey(metricCode, context.agentKey()), List.of()),
                                    baselineByMetricAgent.getOrDefault(new MetricAgentKey(metricCode, context.agentKey()), List.of())
                            ))
                            .toList();
                    return TrendsDriftDashboardResponse.DriftHeatmapRowDto.builder()
                            .agentName(context.agentName())
                            .agentLevel(context.agentLevel())
                            .maxSeverity(maxSeverity(cells.stream().map(TrendsDriftDashboardResponse.DriftHeatmapCellDto::severity).toList()))
                            .cells(cells)
                            .build();
                })
                .sorted(Comparator
                        .comparingInt((TrendsDriftDashboardResponse.DriftHeatmapRowDto row) -> severityRank(row.maxSeverity())).reversed()
                        .thenComparing(row -> nullSafe(row.agentName())))
                .toList();
        List<BigDecimal> zScores = rows.stream()
                .flatMap(row -> row.cells().stream())
                .map(TrendsDriftDashboardResponse.DriftHeatmapCellDto::zScore)
                .filter(Objects::nonNull)
                .toList();
        return TrendsDriftDashboardResponse.DriftHeatmapDto.builder()
                .metricCodes(metricCodes)
                .metricNames(metricCodes.stream().map(code -> profile(code).metricName()).toList())
                .metricGroups(metricGroups(metricCodes))
                .rows(rows)
                .minZScore(zScores.stream().min(Comparator.naturalOrder()).orElse(null))
                .maxZScore(zScores.stream().max(Comparator.naturalOrder()).orElse(null))
                .build();
    }

    private TrendsDriftDashboardResponse.DriftHeatmapCellDto buildHeatmapCell(
            String metricCode,
            AgentContext context,
            List<MetricSample> currentSamples,
            List<MetricSample> baselineSamples
    ) {
        MetricProfile profile = profile(metricCode);
        SampleStats current = stats(metricCode, currentSamples);
        SampleStats baseline = stats(metricCode, baselineSamples);
        BigDecimal currentValue = current.value();
        BigDecimal baselineValue = baseline.value();
        BigDecimal delta = currentValue == null || baselineValue == null
                ? null
                : currentValue.subtract(baselineValue).stripTrailingZeros();
        BigDecimal relativeDelta = relativeDelta(delta, baselineValue);
        BigDecimal zScore = current.zScoreAgainst(baseline);
        SeverityExplanation explanation = explainSeverity(metricCode, currentValue, baselineValue, relativeDelta, zScore);
        String severity = explanation.severity();
        String status = cellStatus(currentValue, baselineValue, severity);
        String sourceType = dominantSourceType(currentSamples);
        String formattedCurrentValue = formatValue(metricCode, currentValue);
        String formattedBaselineValue = formatValue(metricCode, baselineValue);
        String formattedDelta = formatDelta(metricCode, delta);
        return TrendsDriftDashboardResponse.DriftHeatmapCellDto.builder()
                .agentName(context.agentName())
                .agentLevel(context.agentLevel())
                .metricCode(metricCode)
                .metricName(profile.metricName())
                .currentValue(roundValue(metricCode, currentValue))
                .formattedCurrentValue(formattedCurrentValue)
                .baselineValue(roundValue(metricCode, baselineValue))
                .formattedBaselineValue(formattedBaselineValue)
                .delta(roundDelta(delta))
                .formattedDelta(formattedDelta)
                .relativeDeltaPercent(relativeDelta)
                .zScore(zScore)
                .driftScore(driftScore(relativeDelta, zScore, severity))
                .severity(severity)
                .status(status)
                .direction(profile.direction())
                .unit(profile.unit())
                .groupCode(groupCode(metricCode))
                .groupName(groupName(metricCode))
                .sourceType(sourceType)
                .lastSeenAt(current.latestTimestamp())
                .currentSampleCount(current.sampleCount())
                .baselineSampleCount(baseline.sampleCount())
                .currentStdDev(current.stdDev())
                .baselineStdDev(baseline.stdDev())
                .severityReason(explanation.reason())
                .thresholdContext(explanation.thresholdContext())
                .tooltip(heatmapTooltip(profile.metricName(), context.agentName(), formattedCurrentValue, formattedBaselineValue,
                        formattedDelta, relativeDelta, zScore, current.sampleCount(), baseline.sampleCount(), explanation.reason()))
                .build();
    }

    private List<TrendsDriftDashboardResponse.RegressionAnomalyRowDto> regressionRows(
            TrendsDriftDashboardResponse.DriftHeatmapDto heatmap,
            List<AgentRunReadModel> currentRuns,
            Periods periods,
            List<DriftAnomalyRow> anomalyRows
    ) {
        Map<String, Long> runsByAgent = currentRuns.stream()
                .filter(run -> run.agentName() != null && !run.agentName().isBlank())
                .collect(Collectors.groupingBy(run -> agentKey(run.agentName()), Collectors.counting()));
        return heatmap.rows().stream()
                .flatMap(row -> row.cells().stream())
                .filter(cell -> severityRank(cell.severity()) > 0)
                .filter(cell -> !"insufficient_data".equalsIgnoreCase(cell.status()))
                .map(cell -> {
                    DriftAnomalyRow anomaly = matchingAnomaly(cell.metricCode(), cell.agentName(), anomalyRows).orElse(null);
                    List<UUID> relatedRunIds = anomaly == null ? List.of() : parseUuidArray(anomaly.relatedRunIdsJson());
                    long linkedRunCount = relatedRunIds.isEmpty()
                            ? runsByAgent.getOrDefault(agentKey(cell.agentName()), 0L)
                            : relatedRunIds.size();
                    return TrendsDriftDashboardResponse.RegressionAnomalyRowDto.builder()
                            .anomalyId(anomaly == null ? anomalyId(cell.agentName(), cell.metricCode()) : anomaly.anomalyId())
                            .detectedAt(firstNonNull(anomaly == null ? null : anomaly.lastDetectedAt(), cell.lastSeenAt()))
                            .agentName(cell.agentName())
                            .agentLevel(cell.agentLevel())
                            .metricCode(cell.metricCode())
                            .metricName(cell.metricName())
                            .severity(firstNonBlank(normalizeSeverity(anomaly == null ? null : anomaly.severity()), cell.severity()))
                            .delta(cell.delta())
                            .formattedDelta(cell.formattedDelta())
                            .zScore(firstNonNull(anomaly == null ? null : anomaly.zScore(), cell.zScore()))
                            .duration(formatDuration(periods.start(), periods.end()))
                            .status(firstNonBlank(normalizeAlertStatus(anomaly == null ? null : anomaly.status()), cell.status()))
                            .currentValue(cell.currentValue())
                            .formattedCurrentValue(cell.formattedCurrentValue())
                            .baselineValue(cell.baselineValue())
                            .formattedBaselineValue(cell.formattedBaselineValue())
                            .unit(cell.unit())
                            .direction(cell.direction())
                            .linkedRunCount(linkedRunCount)
                            .anomalyType(anomaly == null ? "regression" : anomaly.sourceType())
                            .relatedRunIds(relatedRunIds)
                            .drillDownParams(drillDownParams(cell.metricCode(), cell.agentName(), periods, relatedRunIds))
                            .detectionModel(anomaly == null ? null : anomaly.detectionModel())
                            .confidenceDeltaPct(anomaly == null ? null : anomaly.confidenceDeltaPct())
                            .confidenceLabel(confidenceLabel(anomaly == null ? null : anomaly.confidenceDeltaPct()))
                            .baselineWindowLabel(periodLabel(periods.compareStart(), periods.compareEnd()))
                            .currentWindowLabel(periodLabel(periods.start(), periods.end()))
                            .severityReason(cell.severityReason())
                            .build();
                })
                .toList();
    }

    private TrendsDriftDashboardResponse.SelectedDriftDto selectedDrift(
            TrendsDriftDashboardQuery query,
            Periods periods,
            TrendsDriftDashboardResponse.DriftHeatmapDto heatmap,
            List<TrendsDriftDashboardResponse.RegressionAnomalyRowDto> regressions,
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            List<RecommendationResponse> storedRecommendations,
            List<AgentOpsAuditEventResponse> recentAuditEvents,
            List<DriftAnomalyRow> anomalyRows
    ) {
        Optional<TrendsDriftDashboardResponse.DriftHeatmapCellDto> explicit = heatmap.rows().stream()
                .flatMap(row -> row.cells().stream())
                .filter(cell -> blankToNull(query.selectedMetricCode()) == null || metricMatches(query.selectedMetricCode(), cell.metricCode()))
                .filter(cell -> blankToNull(query.selectedAgentName()) == null || agentKey(query.selectedAgentName()).equals(agentKey(cell.agentName())))
                .max(Comparator
                        .comparingInt((TrendsDriftDashboardResponse.DriftHeatmapCellDto cell) -> severityRank(cell.severity()))
                        .thenComparing(cell -> cell.driftScore() == null ? BigDecimal.ZERO : cell.driftScore()));
        Optional<TrendsDriftDashboardResponse.DriftHeatmapCellDto> top = heatmap.rows().stream()
                .flatMap(row -> row.cells().stream())
                .filter(cell -> severityRank(cell.severity()) > 0)
                .max(Comparator
                        .comparingInt((TrendsDriftDashboardResponse.DriftHeatmapCellDto cell) -> severityRank(cell.severity()))
                        .thenComparing(cell -> cell.driftScore() == null ? BigDecimal.ZERO : cell.driftScore()));
        TrendsDriftDashboardResponse.DriftHeatmapCellDto selected = explicit.or(() -> top).orElse(null);
        if (selected == null) {
            return null;
        }

        List<TrendsDriftDashboardResponse.AffectedAgentDto> affectedAgents = heatmap.rows().stream()
                .flatMap(row -> row.cells().stream())
                .filter(cell -> metricMatches(selected.metricCode(), cell.metricCode()))
                .filter(cell -> severityRank(cell.severity()) > 0)
                .sorted(Comparator
                        .comparingInt((TrendsDriftDashboardResponse.DriftHeatmapCellDto cell) -> severityRank(cell.severity())).reversed()
                        .thenComparing(cell -> cell.driftScore() == null ? BigDecimal.ZERO : cell.driftScore(), Comparator.reverseOrder()))
                .limit(5)
                .map(cell -> TrendsDriftDashboardResponse.AffectedAgentDto.builder()
                        .agentName(cell.agentName())
                        .agentLevel(cell.agentLevel())
                        .currentValue(cell.currentValue())
                        .formattedCurrentValue(cell.formattedCurrentValue())
                        .baselineValue(cell.baselineValue())
                        .formattedBaselineValue(cell.formattedBaselineValue())
                        .delta(cell.delta())
                        .formattedDelta(cell.formattedDelta())
                        .severity(cell.severity())
                        .build())
                .toList();
        String sourceAnomalyId = regressions.stream()
                .filter(row -> metricMatches(selected.metricCode(), row.metricCode()))
                .filter(row -> agentKey(selected.agentName()).equals(agentKey(row.agentName())))
                .map(TrendsDriftDashboardResponse.RegressionAnomalyRowDto::anomalyId)
                .findFirst()
                .orElse(null);
        List<TrendsDriftDashboardResponse.RecommendedActionDto> recommendations = recommendations(
                selected,
                sourceAnomalyId,
                storedRecommendations,
                periods
        );
        DriftAnomalyRow selectedAnomaly = matchingAnomaly(selected.metricCode(), selected.agentName(), anomalyRows).orElse(null);
        List<UUID> selectedRelatedRunIds = selectedAnomaly == null ? List.of() : parseUuidArray(selectedAnomaly.relatedRunIdsJson());
        Map<String, String> selectedDrillDownParams = drillDownParams(
                selected.metricCode(),
                selected.agentName(),
                periods,
                selectedRelatedRunIds
        );

        return TrendsDriftDashboardResponse.SelectedDriftDto.builder()
                .title("Дрейф: " + selected.metricName())
                .metricCode(selected.metricCode())
                .metricName(selected.metricName())
                .agentName(selected.agentName())
                .severity(selected.severity())
                .status(selected.status())
                .explanation(explanation(selected))
                .currentValue(selected.currentValue())
                .formattedCurrentValue(selected.formattedCurrentValue())
                .baselineValue(selected.baselineValue())
                .formattedBaselineValue(selected.formattedBaselineValue())
                .delta(selected.delta())
                .formattedDelta(selected.formattedDelta())
                .relativeDeltaPercent(selected.relativeDeltaPercent())
                .zScore(selected.zScore())
                .periodStart(periods.start())
                .periodEnd(periods.end())
                .compareStart(periods.compareStart())
                .compareEnd(periods.compareEnd())
                .affectedAgents(affectedAgents)
                .verdictChanges(verdictChanges(currentScorecards, baselineScorecards, selected.agentName()))
                .verdictDistribution(verdictDistribution(currentScorecards, baselineScorecards, currentRuns, baselineRuns, selected.agentName()))
                .alertStatus(alertStatus(selectedAnomaly, selected, periods))
                .recommendedActions(recommendations)
                .drillDownParams(selectedDrillDownParams)
                .currentWindowLabel(periodLabel(periods.start(), periods.end()))
                .baselineWindowLabel(periodLabel(periods.compareStart(), periods.compareEnd()))
                .comparePeriodLabel(periodLabel(periods.compareStart(), periods.compareEnd()))
                .severityReason(selected.severityReason())
                .detectionModel(selectedAnomaly == null ? null : selectedAnomaly.detectionModel())
                .confidenceDeltaPct(selectedAnomaly == null ? null : selectedAnomaly.confidenceDeltaPct())
                .relatedLinks(relatedLinks(selected.metricCode(), selected.agentName(), periods, selectedDrillDownParams))
                .recentChanges(recentChanges(query, selected, recentAuditEvents))
                .build();
    }

    private List<TrendsDriftDashboardResponse.RecentChangeDto> recentChanges(
            TrendsDriftDashboardQuery query,
            TrendsDriftDashboardResponse.DriftHeatmapCellDto selected,
            List<AgentOpsAuditEventResponse> auditEvents
    ) {
        return Optional.ofNullable(auditEvents).orElse(List.of()).stream()
                .filter(event -> relevantRecentChange(query, selected, event))
                .sorted(Comparator.comparing(
                        AgentOpsAuditEventResponse::createdAt,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .limit(5)
                .map(event -> TrendsDriftDashboardResponse.RecentChangeDto.builder()
                        .entityType(event.entityType())
                        .entityName(recentChangeEntityName(event))
                        .action(event.action())
                        .actor(event.actor())
                        .changedAt(event.createdAt())
                        .details(event.details() == null ? Map.of() : event.details())
                        .build())
                .toList();
    }

    private boolean relevantRecentChange(
            TrendsDriftDashboardQuery query,
            TrendsDriftDashboardResponse.DriftHeatmapCellDto selected,
            AgentOpsAuditEventResponse event
    ) {
        if (event == null || !RECENT_CHANGE_ENTITY_TYPES.contains(normalizeText(event.entityType()))) {
            return false;
        }
        if (query.projectId() != null && event.projectId() != null && !query.projectId().equals(event.projectId())) {
            return false;
        }
        String entityType = normalizeText(event.entityType());
        if ("evaluation_model_version".equals(entityType)
                && query.modelVersionId() != null
                && event.entityId() != null
                && !query.modelVersionId().equals(event.entityId())) {
            return false;
        }
        if ("metric_definition".equals(entityType) || "metric_threshold".equals(entityType)) {
            return auditDetailsMatchMetric(selected.metricCode(), event.details());
        }
        if ("signal_quality_rule".equals(entityType) || "policy".equals(entityType)) {
            return auditDetailsMatchMetric(selected.metricCode(), event.details()) || policyRelatedMetric(selected.metricCode());
        }
        return true;
    }

    private boolean auditDetailsMatchMetric(String metricCode, Map<String, Object> details) {
        String normalizedMetric = normalizeCode(metricCode);
        if (normalizedMetric.isBlank() || details == null || details.isEmpty()) {
            return true;
        }
        return details.entrySet().stream()
                .filter(entry -> entry.getKey() != null && likelyMetricContextKey(entry.getKey()))
                .map(entry -> normalizeCode(String.valueOf(entry.getValue())))
                .anyMatch(value -> value.contains(normalizedMetric) || normalizedMetric.contains(value));
    }

    private boolean likelyMetricContextKey(String key) {
        String normalizedKey = normalizeText(key);
        return normalizedKey.contains("metric")
                || normalizedKey.contains("signal")
                || "code".equals(normalizedKey)
                || "name".equals(normalizedKey);
    }

    private boolean policyRelatedMetric(String metricCode) {
        String normalized = normalizeCode(metricCode);
        return "policy_compliance".equals(normalized)
                || "hallucination_risk".equals(normalized)
                || "traceability_completeness".equals(normalized)
                || "tool_error_rate".equals(normalized)
                || "baseline_drift".equals(normalized);
    }

    private String recentChangeEntityName(AgentOpsAuditEventResponse event) {
        Map<String, Object> details = event.details() == null ? Map.of() : event.details();
        return firstNonBlank(
                stringValue(details.get("name")),
                stringValue(details.get("code")),
                stringValue(details.get("metricCode")),
                stringValue(details.get("signalCode")),
                stringValue(details.get("version")),
                stringValue(details.get("modelId")),
                event.entityId() == null ? null : event.entityId().toString()
        );
    }

    private List<TrendsDriftDashboardResponse.RecommendedActionDto> recommendations(
            TrendsDriftDashboardResponse.DriftHeatmapCellDto selected,
            String sourceAnomalyId,
            List<RecommendationResponse> storedRecommendations,
            Periods periods
    ) {
        List<TrendsDriftDashboardResponse.RecommendedActionDto> actions = new ArrayList<>();
        Optional.ofNullable(storedRecommendations).orElse(List.of()).stream()
                .filter(recommendation -> recommendationMatchesSelected(recommendation, selected, sourceAnomalyId))
                .map(recommendation -> mapStoredRecommendation(recommendation, selected, sourceAnomalyId, periods))
                .forEach(actions::add);
        return actions.stream()
                .collect(Collectors.toMap(
                        action -> nullSafe(action.metricCode()) + "|" + nullSafe(action.agentName()) + "|" + nullSafe(action.title()).toLowerCase(Locale.ROOT),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ))
                .values()
                .stream()
                .limit(6)
                .toList();
    }

    private boolean recommendationMatchesSelected(
            RecommendationResponse recommendation,
            TrendsDriftDashboardResponse.DriftHeatmapCellDto selected,
            String sourceAnomalyId
    ) {
        if (recommendation == null || selected == null) {
            return false;
        }
        boolean agentMatches = recommendation.agentName() == null
                || selected.agentName() == null
                || agentKey(recommendation.agentName()).equals(agentKey(selected.agentName()));
        if (!agentMatches) {
            return false;
        }

        Map<String, Object> impact = Optional.ofNullable(recommendation.expectedImpact()).orElse(Map.of());
        String recommendationMetricCode = firstNonBlank(
                stringValue(impact.get("metricCode")),
                stringValue(impact.get("sourceMetricCode")),
                stringValue(impact.get("selectedMetricCode")),
                stringValue(impact.get("metric_code"))
        );
        boolean metricMatches = recommendationMetricCode != null
                && metricMatches(recommendationMetricCode, selected.metricCode());
        boolean anomalyMatches = sourceAnomalyId != null && Optional.ofNullable(firstNonBlank(
                        stringValue(impact.get("sourceAnomalyId")),
                        stringValue(impact.get("sourceAnomalyCode")),
                        stringValue(impact.get("anomalyId"))
                ))
                .stream()
                .filter(Objects::nonNull)
                .anyMatch(value -> normalizeCode(value).equals(normalizeCode(sourceAnomalyId)));
        boolean scopedToSelectedAgent = recommendation.agentName() != null && selected.agentName() != null
                && agentKey(recommendation.agentName()).equals(agentKey(selected.agentName()));
        boolean hasExplicitContext = recommendation.metricId() != null
                || recommendation.scorecardId() != null
                || recommendationMetricCode != null
                || anomalyMatches;

        return metricMatches || anomalyMatches || (scopedToSelectedAgent && !hasExplicitContext);
    }

    private TrendsDriftDashboardResponse.RecommendedActionDto mapStoredRecommendation(
            RecommendationResponse recommendation,
            TrendsDriftDashboardResponse.DriftHeatmapCellDto selected,
            String sourceAnomalyId,
            Periods periods
    ) {
        return TrendsDriftDashboardResponse.RecommendedActionDto.builder()
                .code(recommendation.id() == null ? null : recommendation.id().toString())
                .title(recommendation.title())
                .description(recommendation.description())
                .priority(recommendation.priority())
                .status(recommendation.status())
                .actionType("stored_recommendation")
                .sourceAnomalyId(sourceAnomalyId)
                .metricCode(selected.metricCode())
                .agentName(firstNonBlank(recommendation.agentName(), selected.agentName()))
                .expectedImpact(recommendation.expectedImpact())
                .linkParams(drillDownParams(selected.metricCode(), selected.agentName(), periods))
                .build();
    }

    private TrendsDriftDashboardResponse.AlertStatusDto alertStatus(
            DriftAnomalyRow anomaly,
            TrendsDriftDashboardResponse.DriftHeatmapCellDto selected,
            Periods periods
    ) {
        if (anomaly == null) {
            return null;
        }
        List<String> channels = parseStringArray(anomaly.channelsJson());
        OffsetDateTime openedAt = firstNonNull(anomaly.firstDetectedAt(), selected.lastSeenAt(), toOffset(periods.start()));
        OffsetDateTime lastTriggeredAt = firstNonNull(anomaly.lastDetectedAt(), selected.lastSeenAt(), openedAt);
        return TrendsDriftDashboardResponse.AlertStatusDto.builder()
                .sourceAlertId(anomaly.anomalyId())
                .level(firstNonBlank(normalizeSeverity(anomaly.severity()), selected.severity()))
                .createdAt(openedAt)
                .openedAt(openedAt)
                .lastTriggeredAt(lastTriggeredAt)
                .frequency(alertFrequency(openedAt, lastTriggeredAt))
                .channel(channels.isEmpty() ? null : String.join(", ", channels))
                .channels(channels)
                .status(firstNonBlank(normalizeAlertStatus(anomaly.status()), selected.status()))
                .build();
    }

    private String alertFrequency(OffsetDateTime openedAt, OffsetDateTime lastTriggeredAt) {
        if (openedAt == null || lastTriggeredAt == null || !lastTriggeredAt.isAfter(openedAt)) {
            return "однократно";
        }
        Duration duration = Duration.between(openedAt, lastTriggeredAt);
        if (duration.toHours() >= 24) {
            return "дольше суток";
        }
        if (duration.toHours() >= 1) {
            return "в течение " + duration.toHours() + " ч";
        }
        long minutes = Math.max(duration.toMinutes(), 1);
        return "в течение " + minutes + " мин";
    }

    private List<TrendsDriftDashboardResponse.VerdictChangeDto> verdictChanges(
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            String selectedAgentName
    ) {
        Map<String, ScorecardResponse> baselineByAgent = latestScorecardByAgent(baselineScorecards);
        return latestScorecardByAgent(currentScorecards).values().stream()
                .filter(scorecard -> selectedAgentName == null || agentKey(selectedAgentName).equals(agentKey(scorecard.agentName())))
                .map(scorecard -> {
                    ScorecardResponse baseline = baselineByAgent.get(agentKey(scorecard.agentName()));
                    if (baseline == null || Objects.equals(normalizeText(scorecard.verdict()), normalizeText(baseline.verdict()))) {
                        return null;
                    }
                    return TrendsDriftDashboardResponse.VerdictChangeDto.builder()
                            .agentName(scorecard.agentName())
                            .agentLevel(normalizeLevel(scorecard.agentLevel()))
                            .fromVerdict(baseline.verdict())
                            .toVerdict(scorecard.verdict())
                            .currentScore(scorecard.totalScore())
                            .baselineScore(baseline.totalScore())
                            .build();
                })
                .filter(Objects::nonNull)
                .limit(5)
                .toList();
    }

    private List<TrendsDriftDashboardResponse.VerdictDistributionDto> verdictDistribution(
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            String selectedAgentName
    ) {
        Map<String, Long> current = verdictCounts(currentScorecards, currentRuns, selectedAgentName);
        Map<String, Long> baseline = verdictCounts(baselineScorecards, baselineRuns, selectedAgentName);
        long currentTotal = current.values().stream().mapToLong(Long::longValue).sum();
        long baselineTotal = baseline.values().stream().mapToLong(Long::longValue).sum();
        return List.of(
                verdictDistribution("positive", "Позитивный", current, baseline, currentTotal, baselineTotal),
                verdictDistribution("borderline", "Пограничный", current, baseline, currentTotal, baselineTotal),
                verdictDistribution("negative", "Негативный", current, baseline, currentTotal, baselineTotal)
        );
    }

    private Map<String, Long> verdictCounts(
            List<ScorecardResponse> scorecards,
            List<AgentRunReadModel> runs,
            String selectedAgentName
    ) {
        List<String> scorecardVerdicts = Optional.ofNullable(scorecards).orElse(List.of()).stream()
                .filter(scorecard -> selectedAgentName == null || agentKey(selectedAgentName).equals(agentKey(scorecard.agentName())))
                .map(ScorecardResponse::verdict)
                .filter(Objects::nonNull)
                .toList();
        List<String> verdicts = scorecardVerdicts.isEmpty()
                ? Optional.ofNullable(runs).orElse(List.of()).stream()
                        .filter(run -> selectedAgentName == null || agentKey(selectedAgentName).equals(agentKey(run.agentName())))
                        .map(run -> firstNonBlank(run.verdict(), run.status()))
                        .filter(Objects::nonNull)
                        .toList()
                : scorecardVerdicts;
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("positive", 0L);
        counts.put("borderline", 0L);
        counts.put("negative", 0L);
        for (String verdict : verdicts) {
            String category = verdictCategory(verdict);
            if (category != null) {
                counts.put(category, counts.getOrDefault(category, 0L) + 1);
            }
        }
        return counts;
    }

    private TrendsDriftDashboardResponse.VerdictDistributionDto verdictDistribution(
            String category,
            String label,
            Map<String, Long> current,
            Map<String, Long> baseline,
            long currentTotal,
            long baselineTotal
    ) {
        long currentCount = current.getOrDefault(category, 0L);
        long baselineCount = baseline.getOrDefault(category, 0L);
        BigDecimal currentPercent = percent(currentCount, currentTotal);
        BigDecimal baselinePercent = percent(baselineCount, baselineTotal);
        BigDecimal delta = currentPercent == null || baselinePercent == null
                ? null
                : currentPercent.subtract(baselinePercent).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros();
        return TrendsDriftDashboardResponse.VerdictDistributionDto.builder()
                .category(category)
                .label(label)
                .currentCount(currentCount)
                .baselineCount(baselineCount)
                .currentPercent(currentPercent)
                .baselinePercent(baselinePercent)
                .deltaPercent(delta)
                .formattedCurrentPercent(formatPercent(currentPercent))
                .formattedBaselinePercent(formatPercent(baselinePercent))
                .formattedDeltaPercent(formatSignedPercent(delta))
                .build();
    }

    private String verdictCategory(String verdict) {
        String normalized = normalizeText(verdict);
        if (SUCCESS_STATUSES.contains(normalized)) {
            return "positive";
        }
        if (BORDERLINE_STATUSES.contains(normalized)) {
            return "borderline";
        }
        if (FAILURE_STATUSES.contains(normalized)) {
            return "negative";
        }
        return null;
    }

    private TrendsDriftDashboardResponse.FilterStateDto filters(
            TrendsDriftDashboardQuery query,
            Periods periods,
            List<String> metricCodes,
            Map<String, AgentContext> contexts
    ) {
        List<String> agentNames = contexts.values().stream()
                .map(AgentContext::agentName)
                .filter(Objects::nonNull)
                .filter(name -> !name.isBlank())
                .distinct()
                .sorted()
                .toList();
        List<String> agentLevels = contexts.values().stream()
                .map(AgentContext::agentLevel)
                .filter(Objects::nonNull)
                .filter(level -> !level.isBlank())
                .distinct()
                .sorted()
                .toList();
        return TrendsDriftDashboardResponse.FilterStateDto.builder()
                .projectId(query.projectId())
                .modelVersionId(query.modelVersionId())
                .start(periods.start())
                .end(periods.end())
                .compareStart(periods.compareStart())
                .compareEnd(periods.compareEnd())
                .agentName(blankToNull(query.agentName()))
                .agentLevel(blankToNull(query.agentLevel()))
                .metricCodes(metricCodes)
                .severity(blankToNull(query.severity()))
                .status(blankToNull(query.status()))
                .groupBy(firstNonBlank(query.groupBy(), "agent"))
                .interval(firstNonBlank(query.interval(), "day"))
                .selectedMetricCode(blankToNull(query.selectedMetricCode()))
                .selectedAgentName(blankToNull(query.selectedAgentName()))
                .availableMetricCodes(availableMetricCodes())
                .availableAgentNames(agentNames)
                .availableAgentLevels(agentLevels.isEmpty() ? LEVELS : agentLevels)
                .availableSeverities(List.of("critical", "high", "medium", "low", "none"))
                .availableStatuses(List.of("active", "watching", "normal", "resolved", "insufficient_data"))
                .build();
    }

    private TrendsDriftDashboardResponse.DataQualityDto dataQuality(
            List<MetricSample> currentSamples,
            List<MetricSample> baselineSamples,
            boolean baselineFound
    ) {
        List<String> warnings = new ArrayList<>();
        if (currentSamples.isEmpty()) {
            warnings.add("Для выбранных фильтров не найдены текущие замеры.");
        }
        if (!baselineFound) {
            warnings.add("В окне базовой линии нет сопоставимых замеров.");
        }
        if (!baselineSamples.isEmpty() && baselineSamples.size() < 2) {
            warnings.add("В базовой линии меньше двух замеров, поэтому z-оценка может быть недоступна.");
        }
        long sourceCount = currentSamples.stream()
                .map(MetricSample::sourceType)
                .filter(Objects::nonNull)
                .distinct()
                .count();
        if (sourceCount > 1) {
            warnings.add("Панель объединяет исполнительные, оценочные и вычисленные замеры; проверяйте источник метрики при анализе.");
        }
        String status;
        if (currentSamples.isEmpty()) {
            status = "no_data";
        } else if (!baselineFound || baselineSamples.isEmpty()) {
            status = "partial_data";
        } else {
            status = "full_data";
        }
        return TrendsDriftDashboardResponse.DataQualityDto.builder()
                .status(status)
                .currentSampleCount(currentSamples.size())
                .baselineSampleCount(baselineSamples.size())
                .baselineFound(baselineFound)
                .warnings(warnings)
                .notes(warnings.isEmpty() ? List.of("Текущее окно и окно базовой линии сопоставимы.") : warnings)
                .build();
    }

    private Map<String, AgentContext> agentContexts(
            List<ScorecardResponse> currentScorecards,
            List<ScorecardResponse> baselineScorecards,
            List<AgentRunReadModel> currentRuns,
            List<AgentRunReadModel> baselineRuns,
            List<AgentOpsMetricResult> currentMetricResults,
            List<AgentOpsMetricResult> baselineMetricResults
    ) {
        Map<String, AgentContext> contexts = new LinkedHashMap<>();
        for (ScorecardResponse scorecard : concat(currentScorecards, baselineScorecards)) {
            putContext(contexts, scorecard.agentName(), scorecard.agentLevel());
        }
        for (AgentRunReadModel run : concat(currentRuns, baselineRuns)) {
            putContext(contexts, run.agentName(), run.agentLevel());
        }
        for (AgentOpsMetricResult result : concat(currentMetricResults, baselineMetricResults)) {
            putContext(contexts, result.getAgentName(), null);
        }
        return contexts;
    }

    private void putContext(Map<String, AgentContext> contexts, String agentName, String agentLevel) {
        if (agentName == null || agentName.isBlank()) {
            return;
        }
        String key = agentKey(agentName);
        AgentContext current = contexts.get(key);
        String resolvedLevel = firstNonBlank(normalizeLevel(agentLevel), current == null ? null : current.agentLevel());
        contexts.put(key, new AgentContext(key, agentName, resolvedLevel));
    }

    private AgentContext contextFor(String agentName, Map<String, AgentContext> contexts) {
        String key = agentKey(agentName);
        return contexts.getOrDefault(key, new AgentContext(key, agentName, null));
    }

    private TrendsDriftDashboardQuery normalizeQuery(TrendsDriftDashboardQuery query) {
        if (query == null) {
            return new TrendsDriftDashboardQuery(
                    null, null, null, null, null, null, null, null, List.of(), null, null,
                    "agent", "day", null, null, "severity", "desc", 0, DEFAULT_TABLE_LIMIT
            );
        }
        return new TrendsDriftDashboardQuery(
                query.projectId(),
                query.modelVersionId(),
                query.start(),
                query.end(),
                query.compareStart(),
                query.compareEnd(),
                blankToNull(query.agentName()),
                blankToNull(query.agentLevel()),
                query.metricCodes(),
                blankToNull(query.severity()),
                blankToNull(query.status()),
                firstNonBlank(query.groupBy(), "agent"),
                normalizeInterval(query.interval()),
                blankToNull(query.selectedMetricCode()),
                blankToNull(query.selectedAgentName()),
                firstNonBlank(query.sortBy(), "severity"),
                firstNonBlank(query.sortDirection(), "desc"),
                Math.max(query.offset(), 0),
                query.limit() <= 0 ? DEFAULT_TABLE_LIMIT : Math.min(query.limit(), 200)
        );
    }

    private Periods resolvePeriods(TrendsDriftDashboardQuery query) {
        Instant end = query.end() == null ? Instant.now().truncatedTo(ChronoUnit.MINUTES) : query.end();
        Instant start = query.start() == null ? end.minus(7, ChronoUnit.DAYS) : query.start();
        if (end.isBefore(start)) {
            Instant swap = start;
            start = end;
            end = swap;
        }
        Duration duration = Duration.between(start, end);
        if (duration.isZero() || duration.isNegative()) {
            duration = Duration.ofDays(1);
            end = start.plus(duration);
        }
        Instant compareEnd = query.compareEnd() == null ? start : query.compareEnd();
        Instant compareStart = query.compareStart() == null ? compareEnd.minus(duration) : query.compareStart();
        if (compareEnd.isBefore(compareStart)) {
            Instant swap = compareStart;
            compareStart = compareEnd;
            compareEnd = swap;
        }
        return new Periods(start, end, compareStart, compareEnd);
    }

    private BucketPeriods resolveBucketPeriods(Periods periods, String interval, List<MetricSample> currentSamples) {
        boolean hourly = "hour".equalsIgnoreCase(interval);
        OffsetDateTime latest = Optional.ofNullable(currentSamples).orElse(List.of()).stream()
                .map(MetricSample::timestamp)
                .filter(Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(periods.end() == null ? null : toOffset(periods.end()));
        if (latest == null) {
            return new BucketPeriods(null, null, periods.compareStart(), periods.compareEnd());
        }
        OffsetDateTime bucketStart = bucket(latest, hourly);
        OffsetDateTime bucketEnd = hourly ? bucketStart.plusHours(1) : bucketStart.plusDays(1);
        return new BucketPeriods(
                bucketStart.toInstant(),
                bucketEnd.toInstant(),
                periods.compareStart(),
                periods.compareEnd()
        );
    }

    private List<MetricSample> samplesInWindow(List<MetricSample> samples, OffsetDateTime start, OffsetDateTime end) {
        if (start == null || end == null) {
            return Optional.ofNullable(samples).orElse(List.of());
        }
        return Optional.ofNullable(samples).orElse(List.of()).stream()
                .filter(sample -> sample.timestamp() != null)
                .filter(sample -> !sample.timestamp().isBefore(start) && sample.timestamp().isBefore(end))
                .toList();
    }

    private List<String> resolveMetricCodes(List<String> metricCodes) {
        List<String> requested = Optional.ofNullable(metricCodes).orElse(List.of()).stream()
                .filter(Objects::nonNull)
                .flatMap(value -> List.of(value.split(",")).stream())
                .map(this::normalizeCode)
                .filter(code -> !code.isBlank())
                .distinct()
                .toList();
        if (requested.isEmpty()) {
            List<String> available = availableMetricCodes();
            List<String> defaults = DEFAULT_METRIC_CODES.stream()
                    .filter(available::contains)
                    .toList();
            return defaults.isEmpty() ? available.stream().limit(7).toList() : defaults;
        }
        LinkedHashSet<String> resolved = new LinkedHashSet<>();
        requested.forEach(code -> resolved.add(profileExists(code) ? code : normalizeCode(code)));
        return new ArrayList<>(resolved);
    }

    private String[] repositoryMetricCodes(List<String> metricCodes) {
        LinkedHashSet<String> resolved = new LinkedHashSet<>();
        for (String metricCode : Optional.ofNullable(metricCodes).orElse(List.of())) {
            String normalized = normalizeCode(metricCode);
            if (DRIFT_ALIASES.contains(normalized)) {
                resolved.addAll(DRIFT_ALIASES);
            } else if (!normalized.isBlank()) {
                resolved.add(normalized);
            }
        }
        return resolved.toArray(String[]::new);
    }

    private String requestedMetricCode(String rawMetricCode, Set<String> requested) {
        String normalized = normalizeCode(rawMetricCode);
        if (requested.contains(normalized)) {
            return normalized;
        }
        if (DRIFT_ALIASES.contains(normalized)) {
            return requested.stream()
                    .filter(DRIFT_ALIASES::contains)
                    .findFirst()
                    .orElse(null);
        }
        return null;
    }

    private boolean hasSample(List<MetricSample> samples, String metricCode, String agentKey) {
        String normalizedMetric = normalizeCode(metricCode);
        return Optional.ofNullable(samples).orElse(List.of()).stream()
                .anyMatch(sample -> normalizedMetric.equals(sample.metricCode()) && agentKey.equals(agentKey(sample.agentName())));
    }

    private boolean metricMatches(String left, String right) {
        String normalizedLeft = normalizeCode(left);
        String normalizedRight = normalizeCode(right);
        if (normalizedLeft.equals(normalizedRight)) {
            return true;
        }
        return DRIFT_ALIASES.contains(normalizedLeft) && DRIFT_ALIASES.contains(normalizedRight);
    }

    private Optional<BigDecimal> statusRatio(AgentRunReadModel run) {
        String status = normalizeText(firstNonBlank(run.verdict(), run.status()));
        if (SUCCESS_STATUSES.contains(status)) {
            return Optional.of(BigDecimal.valueOf(100));
        }
        if (FAILURE_STATUSES.contains(status)) {
            return Optional.of(BigDecimal.ZERO);
        }
        return Optional.empty();
    }

    private Optional<BigDecimal> reliabilityValue(AgentRunReadModel run) {
        return statusRatio(run).map(success -> {
            BigDecimal penalty = run.retryCount() == null
                    ? BigDecimal.ZERO
                    : BigDecimal.valueOf(Math.min(run.retryCount(), 4) * 5L);
            BigDecimal value = success.subtract(penalty);
            if (value.compareTo(BigDecimal.ZERO) < 0) {
                return BigDecimal.ZERO;
            }
            if (value.compareTo(BigDecimal.valueOf(100)) > 0) {
                return BigDecimal.valueOf(100);
            }
            return value;
        });
    }

    private SampleStats stats(String metricCode, Collection<MetricSample> samples) {
        List<MetricSample> usableSamples = Optional.ofNullable(samples).orElse(List.of()).stream()
                .filter(sample -> sample.value() != null)
                .toList();
        List<BigDecimal> values = usableSamples.stream()
                .map(MetricSample::value)
                .toList();
        if (values.isEmpty()) {
            return SampleStats.empty();
        }
        BigDecimal value = aggregate(metricCode, values);
        OffsetDateTime latest = usableSamples.stream()
                .map(MetricSample::timestamp)
                .filter(Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(null);
        BigDecimal stdDev = stdDev(values);
        return new SampleStats(value, stdDev, values.size(), latest);
    }

    private BigDecimal aggregate(String metricCode, List<BigDecimal> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        String normalized = normalizeCode(metricCode);
        if ("p95_latency_sec".equals(normalized)) {
            List<BigDecimal> sorted = values.stream().sorted().toList();
            int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.95d) - 1);
            return sorted.get(index).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
        }
        if ("total_tokens".equals(normalized)) {
            return values.stream()
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(0, RoundingMode.HALF_UP)
                    .stripTrailingZeros();
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), scaleFor(normalized), RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal stdDev(List<BigDecimal> values) {
        if (values == null || values.size() < 2) {
            return null;
        }
        double avg = values.stream().mapToDouble(BigDecimal::doubleValue).average().orElse(0d);
        double variance = values.stream()
                .mapToDouble(value -> Math.pow(value.doubleValue() - avg, 2))
                .sum() / (values.size() - 1);
        double stdDev = Math.sqrt(variance);
        if (stdDev <= 0d || Double.isNaN(stdDev) || Double.isInfinite(stdDev)) {
            return null;
        }
        return BigDecimal.valueOf(stdDev).setScale(4, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private SeverityExplanation explainSeverity(
            String metricCode,
            BigDecimal current,
            BigDecimal baseline,
            BigDecimal relativeDelta,
            BigDecimal zScore
    ) {
        if (current == null || baseline == null) {
            return new SeverityExplanation(
                    "none",
                    "Недостаточно текущих данных или данных базовой линии для надежной оценки дрейфа.",
                    "Для оценки нужны текущие и базовые значения."
            );
        }
        String severity = severity(metricCode, current, baseline, zScore);
        BigDecimal delta = current.subtract(baseline).stripTrailingZeros();
        String formattedRelative = relativeDelta == null ? "нет данных" : relativeDelta.abs().setScale(1, RoundingMode.HALF_UP).stripTrailingZeros() + "%";
        String formattedZScore = zScore == null ? "нет данных" : zScore.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        String thresholdContext = "Пороги уровня: низкий >= 3%, средний >= 8% или |z| >= 1.5, высокий >= 15% или |z| >= 2.0, критический >= 25% или |z| >= 3.0.";
        if ("none".equals(severity)) {
            return new SeverityExplanation(
                    severity,
                    "Изменение не является регрессией для направления метрики. Текущее отклонение: "
                            + formatDelta(metricCode, delta) + ", относительное: " + formattedRelative
                            + ", z-score: " + formattedZScore + ".",
                    thresholdContext
            );
        }
        return new SeverityExplanation(
                severity,
                "Метрика ухудшилась относительно базовой линии. Отклонение: "
                        + formatDelta(metricCode, delta) + ", относительное: " + formattedRelative
                        + ", z-score: " + formattedZScore + ".",
                thresholdContext
        );
    }

    private String severity(String metricCode, BigDecimal current, BigDecimal baseline, BigDecimal zScore) {
        if (current == null || baseline == null) {
            return "none";
        }
        if (!isDegraded(metricCode, current, baseline)) {
            return "none";
        }
        BigDecimal delta = current.subtract(baseline);
        BigDecimal relative = Optional.ofNullable(relativeDelta(delta, baseline)).orElse(BigDecimal.ZERO).abs();
        BigDecimal zImpact = zScore == null ? BigDecimal.ZERO : zScore.abs().multiply(BigDecimal.TEN);
        BigDecimal impact = relative.max(zImpact);
        if (impact.compareTo(BigDecimal.valueOf(25)) >= 0 || absCompare(zScore, "3.0")) {
            return "critical";
        }
        if (impact.compareTo(BigDecimal.valueOf(15)) >= 0 || absCompare(zScore, "2.0")) {
            return "high";
        }
        if (impact.compareTo(BigDecimal.valueOf(8)) >= 0 || absCompare(zScore, "1.5")) {
            return "medium";
        }
        if (impact.compareTo(BigDecimal.valueOf(3)) >= 0) {
            return "low";
        }
        return "none";
    }

    private boolean absCompare(BigDecimal value, String threshold) {
        return value != null && value.abs().compareTo(new BigDecimal(threshold)) >= 0;
    }

    private boolean isDegraded(String metricCode, BigDecimal current, BigDecimal baseline) {
        int compare = current.compareTo(baseline);
        if (LOWER_IS_BETTER.contains(normalizeCode(metricCode))) {
            return compare > 0;
        }
        return compare < 0;
    }

    private String cellStatus(BigDecimal current, BigDecimal baseline, String severity) {
        if (current == null || baseline == null) {
            return "insufficient_data";
        }
        return switch (severity) {
            case "critical", "high", "medium" -> "active";
            case "low" -> "watching";
            default -> "normal";
        };
    }

    private BigDecimal driftScore(BigDecimal relativeDelta, BigDecimal zScore, String severity) {
        if (severityRank(severity) == 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal relativeScore = relativeDelta == null
                ? BigDecimal.ZERO
                : relativeDelta.abs().divide(BigDecimal.valueOf(100), 3, RoundingMode.HALF_UP);
        BigDecimal zScorePart = zScore == null
                ? BigDecimal.ZERO
                : zScore.abs().divide(BigDecimal.valueOf(3), 3, RoundingMode.HALF_UP);
        return relativeScore.max(zScorePart).min(BigDecimal.ONE).stripTrailingZeros();
    }

    private String deltaDirection(String metricCode, BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null || current.compareTo(baseline) == 0) {
            return "flat";
        }
        return isDegraded(metricCode, current, baseline) ? "degraded" : "improved";
    }

    private BigDecimal relativeDelta(BigDecimal delta, BigDecimal baseline) {
        if (delta == null || baseline == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return delta.multiply(BigDecimal.valueOf(100))
                .divide(baseline.abs(), 2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private BigDecimal normalizeMetricValue(String metricCode, BigDecimal value) {
        if (value == null) {
            return null;
        }
        String normalized = normalizeCode(metricCode);
        if (PERCENT_METRICS.contains(normalized) && value.compareTo(BigDecimal.ONE) <= 0) {
            return value.multiply(BigDecimal.valueOf(100)).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        }
        if ("p95_latency_sec".equals(normalized) && value.compareTo(BigDecimal.valueOf(100)) > 0) {
            return value.divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP).stripTrailingZeros();
        }
        return value.stripTrailingZeros();
    }

    private List<MetricSample> samplesForMetric(Collection<MetricSample> samples, String metricCode) {
        String normalized = normalizeCode(metricCode);
        return Optional.ofNullable(samples).orElse(List.of()).stream()
                .filter(sample -> normalized.equals(sample.metricCode()))
                .toList();
    }

    private OffsetDateTime bucket(OffsetDateTime timestamp, boolean hourly) {
        if (timestamp == null) {
            return null;
        }
        OffsetDateTime utc = timestamp.withOffsetSameInstant(ZoneOffset.UTC);
        if (hourly) {
            return utc.truncatedTo(ChronoUnit.HOURS);
        }
        return utc.truncatedTo(ChronoUnit.DAYS);
    }

    private Comparator<TrendsDriftDashboardResponse.RegressionAnomalyRowDto> regressionComparator(
            String sortBy,
            String sortDirection
    ) {
        Comparator<TrendsDriftDashboardResponse.RegressionAnomalyRowDto> comparator = switch (normalizeText(sortBy)) {
            case "detectedat", "time" -> Comparator.comparing(
                    TrendsDriftDashboardResponse.RegressionAnomalyRowDto::detectedAt,
                    Comparator.nullsLast(Comparator.naturalOrder())
            );
            case "metric", "metriccode" -> Comparator.comparing(row -> nullSafe(row.metricCode()));
            case "agent", "agentname" -> Comparator.comparing(row -> nullSafe(row.agentName()));
            default -> Comparator.comparingInt((TrendsDriftDashboardResponse.RegressionAnomalyRowDto row) -> severityRank(row.severity()));
        };
        if (!"asc".equalsIgnoreCase(sortDirection)) {
            comparator = comparator.reversed();
        }
        return comparator.thenComparing(row -> nullSafe(row.metricCode())).thenComparing(row -> nullSafe(row.agentName()));
    }

    private Map<String, ScorecardResponse> latestScorecardByAgent(List<ScorecardResponse> scorecards) {
        return Optional.ofNullable(scorecards).orElse(List.of()).stream()
                .filter(scorecard -> scorecard.agentName() != null && !scorecard.agentName().isBlank())
                .collect(Collectors.toMap(
                        scorecard -> agentKey(scorecard.agentName()),
                        Function.identity(),
                        (left, right) -> {
                            OffsetDateTime leftAt = firstNonNull(left.calculatedAt(), left.periodEnd(), OffsetDateTime.MIN);
                            OffsetDateTime rightAt = firstNonNull(right.calculatedAt(), right.periodEnd(), OffsetDateTime.MIN);
                            return rightAt.isAfter(leftAt) ? right : left;
                        },
                        LinkedHashMap::new
                ));
    }

    private OffsetDateTime latestScorecardTimestamp(List<ScorecardResponse> scorecards) {
        return Optional.ofNullable(scorecards).orElse(List.of()).stream()
                .map(scorecard -> firstNonNull(scorecard.calculatedAt(), scorecard.periodEnd(), scorecard.periodStart()))
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    private Optional<DriftAnomalyRow> matchingAnomaly(String metricCode, String agentName, List<DriftAnomalyRow> anomalies) {
        return Optional.ofNullable(anomalies).orElse(List.of()).stream()
                .filter(anomaly -> metricMatches(metricCode, anomaly.metricCode()) || metricMatches(metricCode, anomaly.signalCode()))
                .filter(anomaly -> anomaly.agentName() == null || agentName == null || agentKey(anomaly.agentName()).equals(agentKey(agentName)))
                .max(Comparator
                        .comparingInt((DriftAnomalyRow anomaly) -> severityRank(normalizeSeverity(anomaly.severity())))
                        .thenComparing(anomaly -> anomaly.lastDetectedAt() == null ? OffsetDateTime.MIN : anomaly.lastDetectedAt()));
    }

    private List<UUID> parseUuidArray(String rawJson) {
        return parseStringArray(rawJson).stream()
                .map(value -> {
                    try {
                        return UUID.fromString(value);
                    } catch (IllegalArgumentException ex) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    private List<String> parseStringArray(String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return List.of();
        }
        String trimmed = rawJson.trim();
        if ("[]".equals(trimmed) || "null".equalsIgnoreCase(trimmed)) {
            return List.of();
        }
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        if (trimmed.isBlank()) {
            return List.of();
        }
        return List.of(trimmed.split(",")).stream()
                .map(value -> value.trim().replace("\"", ""))
                .filter(value -> !value.isBlank())
                .distinct()
                .toList();
    }

    private Map<String, String> drillDownParams(String metricCode, String agentName, Periods periods) {
        return drillDownParams(metricCode, agentName, periods, List.of());
    }

    private Map<String, String> drillDownParams(String metricCode, String agentName, Periods periods, List<UUID> relatedRunIds) {
        Map<String, String> params = new LinkedHashMap<>();
        putString(params, "metricCode", metricCode);
        putString(params, "agentName", agentName);
        putString(params, "start", periods.start() == null ? null : periods.start().toString());
        putString(params, "end", periods.end() == null ? null : periods.end().toString());
        putString(params, "compareStart", periods.compareStart() == null ? null : periods.compareStart().toString());
        putString(params, "compareEnd", periods.compareEnd() == null ? null : periods.compareEnd().toString());
        putString(params, "metricRiskPath", metricCode == null ? null : "/agentops/metrics/" + metricCode + "/risk-dashboard");
        putString(params, "signalAnomaliesPath", metricCode == null ? null : "/agentops/signal-anomalies?signalCode=" + metricCode);
        putString(params, "securityCompliancePath", "/agentops/security-compliance");
        if (relatedRunIds != null && !relatedRunIds.isEmpty()) {
            UUID runId = relatedRunIds.get(0);
            putString(params, "runId", runId.toString());
            putString(params, "runInspectorPath", "/agentops/run-inspector?runId=" + runId + "&selectedMetricCode=" + metricCode);
        }
        return params;
    }

    private List<TrendsDriftDashboardResponse.RelatedLinkDto> relatedLinks(
            String metricCode,
            String agentName,
            Periods periods,
            Map<String, String> drillDownParams
    ) {
        List<TrendsDriftDashboardResponse.RelatedLinkDto> links = new ArrayList<>();
        String commonQuery = linkQuery(agentName, periods);
        String metricRiskPath = drillDownParams.get("metricRiskPath");
        if (metricRiskPath != null) {
            links.add(TrendsDriftDashboardResponse.RelatedLinkDto.builder()
                    .code("metric_risk")
                    .title("Открыть risk dashboard метрики")
                    .type("metric")
                    .path(metricRiskPath + commonQuery)
                    .build());
        }
        String signalAnomaliesPath = drillDownParams.get("signalAnomaliesPath");
        if (signalAnomaliesPath != null) {
            links.add(TrendsDriftDashboardResponse.RelatedLinkDto.builder()
                    .code("signal_anomalies")
                    .title("Открыть аномалии сигналов")
                    .type("signal")
                    .path(signalAnomaliesPath + (signalAnomaliesPath.contains("?") ? "&" : "?") + trimQuestionMark(commonQuery))
                    .build());
        }
        String runInspectorPath = drillDownParams.get("runInspectorPath");
        if (runInspectorPath != null) {
            links.add(TrendsDriftDashboardResponse.RelatedLinkDto.builder()
                    .code("run_inspector")
                    .title("Открыть инспектор запуска")
                    .type("run")
                    .path(runInspectorPath)
                    .build());
        }
        if ("policy_compliance".equals(normalizeCode(metricCode)) || "baseline_drift".equals(normalizeCode(metricCode))) {
            links.add(TrendsDriftDashboardResponse.RelatedLinkDto.builder()
                    .code("security_compliance")
                    .title("Открыть безопасность и соответствие")
                    .type("compliance")
                    .path("/agentops/security-compliance" + commonQuery)
                    .build());
        }
        return links;
    }

    private String linkQuery(String agentName, Periods periods) {
        Map<String, String> params = new LinkedHashMap<>();
        putString(params, "agentName", agentName);
        putString(params, "start", periods.start() == null ? null : periods.start().toString());
        putString(params, "end", periods.end() == null ? null : periods.end().toString());
        putString(params, "compareStart", periods.compareStart() == null ? null : periods.compareStart().toString());
        putString(params, "compareEnd", periods.compareEnd() == null ? null : periods.compareEnd().toString());
        if (params.isEmpty()) {
            return "";
        }
        return params.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&", "?", ""));
    }

    private String trimQuestionMark(String value) {
        return value == null || !value.startsWith("?") ? nullSafe(value) : value.substring(1);
    }

    private String heatmapTooltip(
            String metricName,
            String agentName,
            String currentValue,
            String baselineValue,
            String delta,
            BigDecimal relativeDelta,
            BigDecimal zScore,
            int currentSampleCount,
            int baselineSampleCount,
            String severityReason
    ) {
        String formattedRelative = relativeDelta == null ? "-" : relativeDelta.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros() + "%";
        String formattedZScore = zScore == null ? "-" : zScore.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        return metricName + " / " + agentName
                + ". Текущее: " + currentValue
                + ". Базовое: " + baselineValue
                + ". Изменение: " + delta
                + ". Относительное изменение: " + formattedRelative
                + ". z-score: " + formattedZScore
                + ". n=" + currentSampleCount + "/" + baselineSampleCount
                + ". " + nullSafe(severityReason);
    }

    private String explanation(TrendsDriftDashboardResponse.DriftHeatmapCellDto cell) {
        if ("insufficient_data".equalsIgnoreCase(cell.status())) {
            return "Недостаточно текущих данных или данных базовой линии, чтобы надежно объяснить этот дрейф.";
        }
        String direction = LOWER_IS_BETTER.contains(cell.metricCode())
                ? "ухудшилась из-за роста значения"
                : "ухудшилась из-за снижения значения";
        return "Метрика «" + cell.metricName() + "» " + direction
                + " относительно базовой линии для агента «" + cell.agentName() + "». Текущее значение: "
                + cell.formattedCurrentValue()
                + ", базовая линия: " + cell.formattedBaselineValue()
                + ", отклонение: " + cell.formattedDelta() + ".";
    }

    private String dataFreshness(List<MetricSample> samples) {
        OffsetDateTime latest = samples.stream()
                .map(MetricSample::timestamp)
                .filter(Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(null);
        if (latest == null) {
            return "no_data";
        }
        Duration age = Duration.between(latest.toInstant(), Instant.now());
        if (age.toHours() < 1) {
            return "fresh";
        }
        if (age.toDays() < 1) {
            return "recent";
        }
        return "stale";
    }

    private String periodLabel(Instant start, Instant end) {
        if (start == null || end == null) {
            return null;
        }
        Instant displayEnd = end;
        if (end.isAfter(start) && OffsetDateTime.ofInstant(end, ZoneOffset.UTC).toLocalTime().toSecondOfDay() == 0) {
            displayEnd = end.minus(1, ChronoUnit.SECONDS);
        }
        String startLabel = PERIOD_DATE_FORMATTER.format(start);
        String endLabel = PERIOD_DATE_FORMATTER.format(displayEnd);
        if (startLabel.equals(endLabel)) {
            return startLabel;
        }
        return startLabel + " - " + endLabel;
    }

    private String confidenceLabel(BigDecimal confidenceDeltaPct) {
        if (confidenceDeltaPct == null) {
            return null;
        }
        BigDecimal abs = confidenceDeltaPct.abs();
        if (abs.compareTo(BigDecimal.valueOf(80)) >= 0) {
            return "high";
        }
        if (abs.compareTo(BigDecimal.valueOf(50)) >= 0) {
            return "medium";
        }
        return "low";
    }

    private String formatDuration(Instant start, Instant end) {
        if (start == null || end == null) {
            return null;
        }
        Duration duration = Duration.between(start, end).abs();
        long days = duration.toDays();
        long hours = duration.minusDays(days).toHours();
        if (days > 0) {
            return days + " д " + hours + " ч";
        }
        long minutes = duration.minusHours(hours).toMinutes();
        return hours + " ч " + minutes + " мин";
    }

    private String anomalyId(String agentName, String metricCode) {
        return normalizeCode(metricCode) + ":" + agentKey(agentName).replace(' ', '_');
    }

    private String maxSeverity(List<String> severities) {
        return Optional.ofNullable(severities).orElse(List.of()).stream()
                .max(Comparator.comparingInt(this::severityRank))
                .orElse("none");
    }

    private int severityRank(String severity) {
        return switch (normalizeText(severity)) {
            case "critical" -> 4;
            case "high" -> 3;
            case "medium" -> 2;
            case "low" -> 1;
            default -> 0;
        };
    }

    private MetricSample sample(String metricCode, String agentName, String agentLevel, BigDecimal value, OffsetDateTime timestamp) {
        return sample(metricCode, agentName, agentLevel, value, timestamp, sourceTypeForMetric(metricCode));
    }

    private MetricSample sample(String metricCode, String agentName, String agentLevel, BigDecimal value, OffsetDateTime timestamp, String sourceType) {
        MetricProfile profile = profile(metricCode);
        return new MetricSample(
                normalizeCode(metricCode),
                profile.metricName(),
                agentName,
                normalizeLevel(agentLevel),
                normalizeMetricValue(metricCode, value),
                timestamp,
                sourceType
        );
    }

    private BigDecimal roundValue(String metricCode, BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(scaleFor(metricCode), RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal roundDelta(BigDecimal value) {
        return value == null ? null : value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private String formatValue(String metricCode, BigDecimal value) {
        if (value == null) {
            return "-";
        }
        MetricProfile profile = profile(metricCode);
        BigDecimal rounded = roundValue(metricCode, value);
        if ("%".equals(profile.unit())) {
            return rounded.toPlainString() + "%";
        }
        if ("$".equals(profile.unit())) {
            return "$" + value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        }
        if ("с".equals(profile.unit())) {
            return rounded.toPlainString() + " с";
        }
        if ("tokens".equals(profile.unit()) || "токены".equals(profile.unit())) {
            return compactNumber(value) + " токенов";
        }
        return rounded.toPlainString();
    }

    private String formatDelta(String metricCode, BigDecimal delta) {
        if (delta == null) {
            return "-";
        }
        String sign = delta.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        MetricProfile profile = profile(metricCode);
        BigDecimal rounded = roundDelta(delta);
        if ("%".equals(profile.unit())) {
            return sign + rounded.toPlainString() + " п.п.";
        }
        if ("$".equals(profile.unit())) {
            return sign + "$" + rounded.toPlainString();
        }
        if ("с".equals(profile.unit())) {
            return sign + rounded.toPlainString() + " с";
        }
        if ("tokens".equals(profile.unit()) || "токены".equals(profile.unit())) {
            return sign + compactNumber(delta) + " токенов";
        }
        return sign + rounded.toPlainString();
    }

    private String compactNumber(BigDecimal value) {
        BigDecimal abs = value.abs();
        String sign = value.compareTo(BigDecimal.ZERO) < 0 ? "-" : "";
        if (abs.compareTo(BigDecimal.valueOf(1_000_000)) >= 0) {
            return sign + abs.divide(BigDecimal.valueOf(1_000_000), 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " млн";
        }
        if (abs.compareTo(BigDecimal.valueOf(1_000)) >= 0) {
            return sign + abs.divide(BigDecimal.valueOf(1_000), 2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " тыс.";
        }
        return value.setScale(0, RoundingMode.HALF_UP).toPlainString();
    }

    private int scaleFor(String metricCode) {
        String normalized = normalizeCode(metricCode);
        if ("cost_per_run_usd".equals(normalized)) {
            return 3;
        }
        if ("p95_latency_sec".equals(normalized) || "drift_score".equals(normalized) || "baseline_drift".equals(normalized)) {
            return 2;
        }
        if ("total_tokens".equals(normalized)) {
            return 0;
        }
        return 1;
    }

    private MetricProfile profile(String metricCode) {
        String normalized = normalizeCode(metricCode);
        MetricProfile catalogProfile = catalogMetricProfiles.get(normalized);
        if (catalogProfile != null) {
            return catalogProfile;
        }
        return METRIC_PROFILES.getOrDefault(
                normalized,
                new MetricProfile(normalized, titleCase(normalized), null, LOWER_IS_BETTER.contains(normalized) ? "lower_is_better" : "higher_is_better")
        );
    }

    private boolean profileExists(String metricCode) {
        String normalized = normalizeCode(metricCode);
        return METRIC_PROFILES.containsKey(normalized) || catalogMetricProfiles.containsKey(normalized);
    }

    private void refreshMetricProfiles(List<AgentOpsMetricDefinition> metricDefinitions) {
        if (metricDefinitions == null || metricDefinitions.isEmpty()) {
            catalogMetricProfiles = Map.of();
            return;
        }
        catalogMetricProfiles = metricDefinitions.stream()
                .filter(AgentOpsMetricDefinition::isActive)
                .filter(metric -> metric.getCode() != null && !metric.getCode().isBlank())
                .collect(Collectors.toMap(
                        metric -> normalizeCode(metric.getCode()),
                        metric -> new MetricProfile(
                                normalizeCode(metric.getCode()),
                                firstNonBlank(metric.getName(), metric.getShortName(), metric.getCode()),
                                displayUnit(metric.getUnit()),
                                firstNonBlank(metric.getDirection(), "higher_is_better")
                        ),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private List<String> availableMetricCodes() {
        LinkedHashSet<String> codes = new LinkedHashSet<>(catalogMetricProfiles.keySet());
        return new ArrayList<>(codes);
    }

    private String displayUnit(String unit) {
        String normalized = normalizeCode(unit);
        return switch (normalized) {
            case "ratio", "percent", "percentage" -> "%";
            case "usd", "dollar", "dollars" -> "$";
            case "second", "seconds", "sec", "s" -> "с";
            case "token", "tokens" -> "токены";
            default -> unit;
        };
    }

    private List<TrendsDriftDashboardResponse.MetricGroupHeaderDto> metricGroups(List<String> metricCodes) {
        List<TrendsDriftDashboardResponse.MetricGroupHeaderDto> groups = new ArrayList<>();
        String currentGroup = null;
        int start = 0;
        List<String> currentMetricCodes = new ArrayList<>();
        for (int index = 0; index < metricCodes.size(); index++) {
            String metricCode = metricCodes.get(index);
            String groupCode = groupCode(metricCode);
            if (currentGroup == null) {
                currentGroup = groupCode;
                start = index;
            }
            if (!currentGroup.equals(groupCode)) {
                groups.add(metricGroup(currentGroup, start, currentMetricCodes));
                currentGroup = groupCode;
                start = index;
                currentMetricCodes = new ArrayList<>();
            }
            currentMetricCodes.add(metricCode);
        }
        if (currentGroup != null) {
            groups.add(metricGroup(currentGroup, start, currentMetricCodes));
        }
        return groups;
    }

    private TrendsDriftDashboardResponse.MetricGroupHeaderDto metricGroup(
            String groupCode,
            int start,
            List<String> metricCodes
    ) {
        return TrendsDriftDashboardResponse.MetricGroupHeaderDto.builder()
                .groupCode(groupCode)
                .groupName(groupName(groupCode))
                .startIndex(start)
                .span(metricCodes.size())
                .metricCodes(metricCodes)
                .build();
    }

    private String groupCode(String metricCode) {
        return switch (normalizeCode(metricCode)) {
            case "success_rate", "reliability" -> "answer_quality";
            case "hallucination_risk" -> "safety";
            case "policy_compliance" -> "compliance";
            case "p95_latency_sec", "cost_per_run_usd", "total_tokens" -> "performance";
            case "tool_error_rate" -> "tooling";
            case "traceability_completeness" -> "traceability";
            case "scenario_coverage" -> "coverage";
            case "baseline_drift", "drift_score" -> "drift";
            default -> "other";
        };
    }

    private String groupName(String metricOrGroupCode) {
        return switch (normalizeCode(metricOrGroupCode)) {
            case "answer_quality" -> "Качество ответов";
            case "safety" -> "Безопасность";
            case "compliance" -> "Соответствие";
            case "performance" -> "Производительность";
            case "tooling" -> "Инструменты";
            case "traceability" -> "Трассируемость";
            case "coverage" -> "Покрытие";
            case "drift" -> "Дрейф от базовой линии";
            case "other" -> "Прочие";
            default -> groupName(groupCode(metricOrGroupCode));
        };
    }

    private String dominantSourceType(List<MetricSample> samples) {
        return Optional.ofNullable(samples).orElse(List.of()).stream()
                .map(MetricSample::sourceType)
                .filter(Objects::nonNull)
                .filter(source -> !source.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .entrySet()
                .stream()
                .max(Map.Entry.<String, Long>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey)
                .orElse("unknown");
    }

    private String sourceTypeForMetric(String metricCode) {
        return switch (normalizeCode(metricCode)) {
            case "success_rate", "reliability", "p95_latency_sec", "cost_per_run_usd", "total_tokens" -> "runtime";
            case "scenario_coverage" -> "coverage";
            case "baseline_drift", "drift_score" -> "derived_drift";
            default -> "metric_result";
        };
    }

    private BigDecimal percent(long count, long total) {
        if (total <= 0) {
            return null;
        }
        return BigDecimal.valueOf(count)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private String formatPercent(BigDecimal value) {
        return value == null ? "-" : value.toPlainString() + "%";
    }

    private String formatSignedPercent(BigDecimal value) {
        if (value == null) {
            return "-";
        }
        String sign = value.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        return sign + value.toPlainString() + " п.п.";
    }

    private String normalizeSeverity(String severity) {
        return switch (normalizeText(severity)) {
            case "critical" -> "critical";
            case "high", "warning" -> "high";
            case "medium" -> "medium";
            case "low", "info" -> "low";
            default -> null;
        };
    }

    private String normalizeAlertStatus(String status) {
        return switch (normalizeText(status)) {
            case "active", "open" -> "active";
            case "watching", "acknowledged", "investigating" -> "watching";
            case "resolved", "closed" -> "resolved";
            case "suppressed" -> "suppressed";
            default -> null;
        };
    }

    private String titleCase(String code) {
        if (code == null || code.isBlank()) {
            return "Метрика";
        }
        return List.of(code.split("_")).stream()
                .filter(part -> !part.isBlank())
                .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1))
                .collect(Collectors.joining(" "));
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String normalizeText(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace("-", "_");
    }

    private String normalizeInterval(String interval) {
        return "hour".equalsIgnoreCase(interval) ? "hour" : "day";
    }

    private String normalizeLevel(String level) {
        if (level == null || level.isBlank()) {
            return null;
        }
        String normalized = level.trim().toUpperCase(Locale.ROOT).replace("LEVEL_", "L");
        for (String knownLevel : LEVELS) {
            if (knownLevel.equals(normalized) || normalized.contains(knownLevel)) {
                return knownLevel;
            }
        }
        return normalized;
    }

    private String agentKey(String agentName) {
        return agentName == null ? "" : agentName.trim().toLowerCase(Locale.ROOT);
    }

    private boolean matches(String expected, String actual) {
        return expected == null || expected.isBlank() || normalizeText(expected).equals(normalizeText(actual));
    }

    private boolean matchesSearch(String search, String value) {
        return search == null
                || search.isBlank()
                || (value != null && value.toLowerCase(Locale.ROOT).contains(search.trim().toLowerCase(Locale.ROOT)));
    }

    private boolean matchesLevel(String expected, String actual) {
        String normalizedExpected = normalizeLevel(expected);
        return normalizedExpected == null || normalizedExpected.equals(normalizeLevel(actual));
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private String stringValue(Object value) {
        return value == null || value.toString().isBlank() ? null : value.toString();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private <T> List<T> concat(List<T> left, List<T> right) {
        List<T> result = new ArrayList<>();
        result.addAll(Optional.ofNullable(left).orElse(List.of()));
        result.addAll(Optional.ofNullable(right).orElse(List.of()));
        return result;
    }

    private void putString(Map<String, String> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }

    private record Periods(
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd
    ) {
    }

    private record BucketPeriods(
            Instant currentBucketStart,
            Instant currentBucketEnd,
            Instant baselineWindowStart,
            Instant baselineWindowEnd
    ) {
    }

    private record CoveragePair(
            AgentMetricsScenarioCoverageService.CoverageSnapshot current,
            AgentMetricsScenarioCoverageService.CoverageSnapshot baseline
    ) {
    }

    private record MetricProfile(
            String metricCode,
            String metricName,
            String unit,
            String direction
    ) {
    }

    private record AgentContext(
            String agentKey,
            String agentName,
            String agentLevel
    ) {
    }

    private record MetricAgentKey(
            String metricCode,
            String agentKey
    ) {
    }

    private record MetricSample(
            String metricCode,
            String metricName,
            String agentName,
            String agentLevel,
            BigDecimal value,
            OffsetDateTime timestamp,
            String sourceType
    ) {
    }

    private record SampleStats(
            BigDecimal value,
            BigDecimal stdDev,
            int sampleCount,
            OffsetDateTime latestTimestamp
    ) {
        static SampleStats empty() {
            return new SampleStats(null, null, 0, null);
        }

        BigDecimal zScoreAgainst(SampleStats baseline) {
            if (value == null || baseline == null || baseline.value() == null || baseline.stdDev() == null
                    || baseline.stdDev().compareTo(BigDecimal.ZERO) == 0) {
                return null;
            }
            return value.subtract(baseline.value())
                    .divide(baseline.stdDev(), 2, RoundingMode.HALF_UP)
                    .stripTrailingZeros();
        }
    }

    private record SeverityExplanation(
            String severity,
            String reason,
            String thresholdContext
    ) {
    }
}
