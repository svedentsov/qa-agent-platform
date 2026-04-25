package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.application.query.CostPerformanceQueryValidator;
import com.svedentsov.qa.agent.dashboard.domain.AgentMetricsService;
import com.svedentsov.qa.agent.dashboard.domain.AlertService;
import com.svedentsov.qa.agent.dashboard.domain.AnomalyDetectionService;
import com.svedentsov.qa.agent.dashboard.model.AlertDto;
import com.svedentsov.qa.agent.dashboard.model.AgentExecutionEvent;
import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agent.history.AgentExecutionHistoryService;
import com.svedentsov.qa.agent.registry.AgentRegistryService;
import com.svedentsov.qa.agentops.api.dto.request.CostPerformanceQuery;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.application.mapper.ObservabilityResponseMapper;
import com.svedentsov.qa.agentops.domain.budget.service.BudgetComplianceService;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.metrics.service.SlaMetricsCalculator;
import com.svedentsov.qa.agentops.domain.recommendation.service.EfficiencyRecommendationService;
import com.svedentsov.qa.shared.metrics.MetricService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ObservabilityDashboardService {

    private static final int HISTORY_LIMIT = 2000;
    private static final int RUN_ROWS_LIMIT = 20;
    private static final Duration SUBQUERY_TIMEOUT = Duration.ofSeconds(3);

    private final AgentMetricsService agentMetricsService;
    private final AlertService alertService;
    private final AnomalyDetectionService anomalyDetectionService;
    private final AgentExecutionHistoryService executionHistoryService;
    private final ObservabilityResponseMapper mapper;
    private final CostPerformanceQueryValidator queryValidator;
    private final BudgetComplianceService budgetComplianceService;
    private final EfficiencyRecommendationService recommendationService;
    private final SlaMetricsCalculator slaMetricsCalculator;
    private final ObservabilitySnapshotService snapshotService;
    private final MetricService metricService;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentRegistryService agentRegistryService;
    private final DatabaseClient databaseClient;

    @Value("${spring.ai.ollama.chat.options.model:${app.llm.fallback-model:unknown}}")
    private String defaultModelName;

    @Value("${app.finops.quotas.costs.input:0.001}")
    private double inputCostPer1kDefault = 0.001;

    @Value("${app.finops.quotas.costs.output:0.003}")
    private double outputCostPer1kDefault = 0.003;

    public Mono<CostPerformanceDashboardResponse> getCostPerformanceDashboard(CostPerformanceQuery query) {
        queryValidator.validate(query);
        CostPerformanceQuery enrichedQuery = withComparePeriod(query);

        return metricService.recordTimer("agentops.observability.dashboard.latency", () ->
                snapshotService.findActual(enrichedQuery)
                        .switchIfEmpty(buildLiveDashboard(enrichedQuery)
                                .flatMap(response -> snapshotService.save(enrichedQuery, response, 60).thenReturn(response))));
    }

    private Mono<CostPerformanceDashboardResponse> buildLiveDashboard(CostPerformanceQuery enrichedQuery) {

        Mono<AgentMetricsSummary> summaryMono =
                agentMetricsService.getMetricsSummary(enrichedQuery.start(), enrichedQuery.end(), enrichedQuery.granularity())
                        .timeout(SUBQUERY_TIMEOUT)
                        .onErrorReturn(AgentMetricsSummary.builder().build());
        Mono<CostMetricsDto> costMono =
                agentMetricsService.getCostMetrics(enrichedQuery.start(), enrichedQuery.end())
                        .timeout(SUBQUERY_TIMEOUT)
                        .onErrorReturn(CostMetricsDto.builder().build());

        Mono<AgentMetricsSummary> compareSummaryMono =
                agentMetricsService.getMetricsSummary(enrichedQuery.compareStart(), enrichedQuery.compareEnd(), enrichedQuery.granularity())
                        .timeout(SUBQUERY_TIMEOUT)
                        .onErrorReturn(AgentMetricsSummary.builder().build());
        Mono<CostMetricsDto> compareCostMono =
                agentMetricsService.getCostMetrics(enrichedQuery.compareStart(), enrichedQuery.compareEnd())
                        .timeout(SUBQUERY_TIMEOUT)
                        .onErrorReturn(CostMetricsDto.builder().build());

        Mono<List<AgentExecutionHistory>> historyMono = (enrichedQuery.projectId() == null
                ? executionHistoryService.getExecutionsBetween(toOffset(enrichedQuery.start()), toOffset(enrichedQuery.end()), HISTORY_LIMIT)
                : executionHistoryService.getProjectHistory(enrichedQuery.projectId(), 0, HISTORY_LIMIT))
                .collectList()
                .timeout(SUBQUERY_TIMEOUT)
                .onErrorReturn(List.of());
        Mono<List<AgentRunReadModel>> runsReadModelMono = runReadModelRepository
                .findRuns(enrichedQuery.start(), enrichedQuery.end(), enrichedQuery.projectId(), RUN_ROWS_LIMIT * 4)
                .collectList()
                .timeout(SUBQUERY_TIMEOUT)
                .onErrorReturn(List.of());
        Mono<List<AgentRunReadModel>> compareRunsReadModelMono = runReadModelRepository
                .findRuns(enrichedQuery.compareStart(), enrichedQuery.compareEnd(), enrichedQuery.projectId(), RUN_ROWS_LIMIT * 4)
                .collectList()
                .timeout(SUBQUERY_TIMEOUT)
                .onErrorReturn(List.of());
        Mono<LlmUsageFallback> llmUsageFallbackMono = loadLlmUsageFallback(
                        enrichedQuery.start(), enrichedQuery.end(), enrichedQuery.granularity())
                .timeout(SUBQUERY_TIMEOUT)
                .onErrorReturn(LlmUsageFallback.empty());
        Mono<LlmUsageFallback> compareLlmUsageFallbackMono = loadLlmUsageFallback(
                        enrichedQuery.compareStart(), enrichedQuery.compareEnd(), enrichedQuery.granularity())
                .timeout(SUBQUERY_TIMEOUT)
                .onErrorReturn(LlmUsageFallback.empty());

        Mono<List<AlertDto>> alertsMono = alertService
                .getAlerts(AlertDto.AlertStatus.ACTIVE, null, null, 20)
                .map(AlertDto.AlertListResponse::getAlerts)
                .defaultIfEmpty(List.of())
                .timeout(SUBQUERY_TIMEOUT)
                .onErrorReturn(List.of());

        Mono<List<AnomalyDetectionService.AnomalyResult>> anomaliesMono = Mono.fromCallable(() -> {
            List<AgentExecutionEvent> events = agentMetricsService.getActiveExecutions();
            return anomalyDetectionService.checkAllAgentsForAnomalies(events).blockOptional().orElse(List.of());
        }).timeout(SUBQUERY_TIMEOUT)
                .onErrorReturn(List.of());

        return Mono.zip(
                        Mono.zip(summaryMono, costMono, compareSummaryMono, compareCostMono, historyMono, alertsMono, anomaliesMono, runsReadModelMono),
                        compareRunsReadModelMono,
                        llmUsageFallbackMono,
                        compareLlmUsageFallbackMono
                )
                .map(combined -> {
                    var tuple = combined.getT1();
                    List<AgentRunReadModel> compareRunReadModels = enrichRunReadModelsWithRegistry(combined.getT2());
                    LlmUsageFallback llmUsageFallback = combined.getT3();
                    LlmUsageFallback compareLlmUsageFallback = combined.getT4();

                    AgentMetricsSummary summary = applySummaryFallback(tuple.getT1(), tuple.getT8());
                    CostMetricsDto costMetrics = applyCostFallback(
                            tuple.getT2(), tuple.getT8(), enrichedQuery.start(), enrichedQuery.end(), enrichedQuery.granularity());
                    costMetrics = applyLlmUsageFallback(
                            costMetrics, llmUsageFallback, tuple.getT8(), enrichedQuery.projectId(), enrichedQuery.granularity());
                    AgentMetricsSummary compareSummary = applySummaryFallback(tuple.getT3(), compareRunReadModels);
                    CostMetricsDto compareCost = applyCostFallback(
                            tuple.getT4(), compareRunReadModels, enrichedQuery.compareStart(), enrichedQuery.compareEnd(), enrichedQuery.granularity());
                    compareCost = applyLlmUsageFallback(
                            compareCost, compareLlmUsageFallback, compareRunReadModels, enrichedQuery.projectId(), enrichedQuery.granularity());
                    List<AgentExecutionHistory> histories = tuple.getT5();
                    List<AlertDto> alerts = tuple.getT6();
                    List<AnomalyDetectionService.AnomalyResult> anomalies = tuple.getT7();
                    List<AgentRunReadModel> runReadModels = enrichRunReadModelsWithRegistry(tuple.getT8());

                    long slaBreaches = slaMetricsCalculator.calculateSlaBreaches(summary);
                    CostPerformanceDashboardResponse.BudgetDto budget = budgetComplianceService.buildBudget(costMetrics);
                    CostPerformanceDashboardResponse.TokenComplianceDto tokenCompliance = budgetComplianceService.buildTokenCompliance(budget);
                    CostPerformanceDashboardResponse.EfficiencyIndexDto efficiencyIndex =
                            mapper.buildEfficiencyIndex(summary, costMetrics, compareCost);
                    List<AgentRunReadModel> scopedRuns = applyRunFilters(runReadModels, enrichedQuery.model(), enrichedQuery.agentGroup());

                    List<CostPerformanceDashboardResponse.ModelComparisonRowDto> modelComparison =
                            mapper.mapModelComparison(summary, runReadModels);
                    if (enrichedQuery.model() != null && !enrichedQuery.model().isBlank()) {
                        String modelFilter = enrichedQuery.model().toLowerCase();
                        modelComparison = modelComparison.stream()
                                .filter(row -> row.modelName() != null && row.modelName().toLowerCase().contains(modelFilter))
                                .toList();
                    }

                    List<CostPerformanceDashboardResponse.AgentGroupCostDto> groupCost =
                            scopedRuns.isEmpty() ? mapper.mapAgentGroupCosts(costMetrics) : mapper.mapAgentGroupCosts(scopedRuns);
                    List<CostPerformanceDashboardResponse.AgentGroupCostTrendDto> groupCostTrend =
                            mapper.mapAgentGroupCostTrend(
                                    scopedRuns.isEmpty() ? runReadModels : scopedRuns,
                                    enrichedQuery.start(),
                                    enrichedQuery.end(),
                                    enrichedQuery.granularity()
                            );

                    List<CostPerformanceDashboardResponse.AgentRunRowDto> runs =
                            mapper.mapRunsFromReadModel(runReadModels, RUN_ROWS_LIMIT * 4);
                    runs = enrichMissingRunMetadata(runs);
                    if (enrichedQuery.model() != null && !enrichedQuery.model().isBlank()) {
                        String modelFilter = enrichedQuery.model().toLowerCase();
                        runs = runs.stream()
                                .filter(row -> row.modelName() != null && row.modelName().toLowerCase().contains(modelFilter))
                                .toList();
                    }
                    if (enrichedQuery.agentGroup() != null && !enrichedQuery.agentGroup().isBlank()) {
                        String groupFilter = enrichedQuery.agentGroup().toLowerCase();
                        runs = runs.stream()
                                .filter(row -> row.agentLevel() != null && row.agentLevel().toLowerCase().contains(groupFilter))
                                .toList();
                    }
                    runs = runs.stream()
                            .sorted(Comparator.comparing(CostPerformanceDashboardResponse.AgentRunRowDto::startedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                            .limit(RUN_ROWS_LIMIT)
                            .toList();

                    List<CostPerformanceDashboardResponse.KpiCardDto> kpis = mapper.buildKpis(summary, costMetrics, compareSummary, compareCost)
                            .stream()
                            .map(kpi -> "failed_exec".equals(kpi.key())
                                    ? CostPerformanceDashboardResponse.KpiCardDto.builder()
                                    .key(kpi.key())
                                    .title(kpi.title())
                                    .value(slaBreaches)
                                    .formattedValue(String.valueOf(slaBreaches))
                                    .unit(kpi.unit())
                                    .secondaryValue(kpi.secondaryValue())
                                    .secondaryLabel(kpi.secondaryLabel())
                                    .deltaPercent(kpi.deltaPercent())
                                    .deltaDirection(kpi.deltaDirection())
                                    .build()
                                    : kpi)
                            .toList();

                    return CostPerformanceDashboardResponse.builder()
                            .headerMeta(CostPerformanceDashboardResponse.HeaderMetaDto.builder()
                                    .generatedAt(Instant.now())
                                    .autoRefreshSeconds(60)
                                    .dataFreshness("near-real-time")
                                    .build())
                            .kpis(kpis)
                            .costTrend(mapper.mapCostTrend(costMetrics, enrichedQuery.granularity()))
                            .latencyTrend(mapper.mapLatencyTrend(histories, enrichedQuery.granularity()))
                            .agentGroupCost(groupCost)
                            .agentGroupCostTrend(groupCostTrend)
                            .modelComparison(modelComparison)
                            .runs(runs)
                            .budget(budget)
                            .tokenCompliance(tokenCompliance)
                            .costAnomalies(mapAnomalies(anomalies, alerts))
                            .efficiencyRecommendations(recommendationService.buildRecommendations(summary, costMetrics, compareCost))
                            .efficiencyIndex(efficiencyIndex)
                            .build();
                });
    }

    private List<AgentRunReadModel> applyRunFilters(List<AgentRunReadModel> runs, String modelFilterRaw, String groupFilterRaw) {
        if (runs == null || runs.isEmpty()) {
            return List.of();
        }

        String modelFilter = modelFilterRaw != null ? modelFilterRaw.trim().toLowerCase(Locale.ROOT) : "";
        String groupFilter = groupFilterRaw != null ? groupFilterRaw.trim().toLowerCase(Locale.ROOT) : "";

        return runs.stream()
                .filter(run -> {
                    if (modelFilter.isEmpty()) {
                        return true;
                    }
                    return run.modelName() != null && run.modelName().toLowerCase(Locale.ROOT).contains(modelFilter);
                })
                .filter(run -> {
                    if (groupFilter.isEmpty()) {
                        return true;
                    }
                    String level = normalizeGroupLabel(run.agentLevel(), run.agentName());
                    return level.toLowerCase(Locale.ROOT).contains(groupFilter);
                })
                .toList();
    }

    private String normalizeGroupLabel(String agentLevel, String agentName) {
        String source = (agentLevel != null && !agentLevel.isBlank()) ? agentLevel : agentName;
        if (source == null || source.isBlank()) {
            return "UNKNOWN";
        }
        String upper = source.toUpperCase(Locale.ROOT);
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("L\\s*([2-6])").matcher(upper);
        if (matcher.find()) {
            return "L" + matcher.group(1);
        }
        java.util.regex.Matcher levelMatcher = java.util.regex.Pattern.compile("LEVEL\\s*([2-6])").matcher(upper);
        if (levelMatcher.find()) {
            return "L" + levelMatcher.group(1);
        }
        return "UNKNOWN";
    }

    private CostPerformanceQuery withComparePeriod(CostPerformanceQuery query) {
        if (query.compareStart() != null && query.compareEnd() != null) {
            return query;
        }

        Duration period = Duration.between(query.start(), query.end());
        Instant compareEnd = query.start();
        Instant compareStart = compareEnd.minus(period);

        return CostPerformanceQuery.builder()
                .start(query.start())
                .end(query.end())
                .compareStart(compareStart)
                .compareEnd(compareEnd)
                .granularity(query.granularity())
                .projectId(query.projectId())
                .agentGroup(query.agentGroup())
                .model(query.model())
                .build();
    }

    private List<CostPerformanceDashboardResponse.CostAnomalyDto> mapAnomalies(
            List<AnomalyDetectionService.AnomalyResult> anomalies,
            List<AlertDto> alerts
    ) {
        List<CostPerformanceDashboardResponse.CostAnomalyDto> anomalyRows = anomalies.stream()
                .limit(10)
                .map(a -> CostPerformanceDashboardResponse.CostAnomalyDto.builder()
                        .title("%s anomaly for %s".formatted(a.getMetricName(), a.getAgentId()))
                        .metricName(a.getMetricName())
                        .currentValue(a.getCurrentValue())
                        .deviationPercent(a.getDeviationPercent())
                        .severity(a.getAnomalyType() != null ? a.getAnomalyType().name() : "WARNING")
                        .build())
                .toList();

        if (!anomalyRows.isEmpty()) {
            return anomalyRows;
        }

        return alerts.stream()
                .limit(10)
                .map(a -> CostPerformanceDashboardResponse.CostAnomalyDto.builder()
                        .title(a.getTitle())
                        .metricName(a.getMetricName())
                        .currentValue(a.getMetricValue())
                        .deviationPercent(null)
                        .severity(a.getSeverity() != null ? a.getSeverity().name() : "INFO")
                        .build())
                .toList();
    }

    private OffsetDateTime toOffset(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private AgentMetricsSummary applySummaryFallback(AgentMetricsSummary summary, List<AgentRunReadModel> runs) {
        AgentMetricsSummary result = summary != null ? summary : AgentMetricsSummary.builder().build();
        if (runs == null || runs.isEmpty()) {
            return result;
        }

        long successfulRuns = runs.stream()
                .filter(run -> run.status() != null && run.status().toUpperCase(Locale.ROOT).contains("SUCCESS"))
                .count();
        long failedRuns = runs.stream()
                .filter(run -> run.status() != null && (run.status().toUpperCase(Locale.ROOT).contains("FAIL")
                        || run.status().toUpperCase(Locale.ROOT).contains("ERROR")
                        || run.status().toUpperCase(Locale.ROOT).contains("REJECT")))
                .count();
        double avgDurationMs = runs.stream()
                .map(AgentRunReadModel::durationMs)
                .filter(Objects::nonNull)
                .mapToLong(Long::longValue)
                .average()
                .orElse(0.0);
        long totalDurationMs = runs.stream()
                .map(AgentRunReadModel::durationMs)
                .filter(Objects::nonNull)
                .mapToLong(Long::longValue)
                .sum();
        long totalTokens = runs.stream()
                .mapToLong(this::normalizeTotalTokens)
                .sum();
        double totalCostUsd = runs.stream()
                .map(AgentRunReadModel::costUsd)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .sum();

        if (result.getTotalExecutions() <= 0) {
            result.setTotalExecutions(runs.size());
        }
        if (result.getSuccessfulExecutions() <= 0 && successfulRuns > 0) {
            result.setSuccessfulExecutions(successfulRuns);
        }
        if (result.getFailedExecutions() <= 0 && failedRuns > 0) {
            result.setFailedExecutions(failedRuns);
        }
        if (result.getSuccessRate() <= 0 && result.getTotalExecutions() > 0) {
            result.setSuccessRate((double) result.getSuccessfulExecutions() / result.getTotalExecutions() * 100.0);
        }
        if (result.getAvgDurationMs() <= 0 && avgDurationMs > 0) {
            result.setAvgDurationMs(avgDurationMs);
        }
        if (result.getTotalDurationMs() <= 0 && totalDurationMs > 0) {
            result.setTotalDurationMs(totalDurationMs);
        }
        if (result.getTotalTokens() <= 0 && totalTokens > 0) {
            result.setTotalTokens(totalTokens);
        }
        if (result.getTotalCostUsd() <= 0 && totalCostUsd > 0) {
            result.setTotalCostUsd(totalCostUsd);
        }
        if (result.getModelMetrics() == null || result.getModelMetrics().isEmpty()) {
            result.setModelMetrics(buildModelMetricsFallback(runs));
        }
        return result;
    }

    private CostMetricsDto applyCostFallback(
            CostMetricsDto costMetrics,
            List<AgentRunReadModel> runs,
            Instant start,
            Instant end,
            String granularity
    ) {
        CostMetricsDto result = costMetrics != null ? costMetrics : CostMetricsDto.builder().build();
        if (runs == null || runs.isEmpty()) {
            return result;
        }

        long inputTokens = runs.stream()
                .mapToLong(run -> Optional.ofNullable(run.inputTokens()).orElse(0))
                .sum();
        long outputTokens = runs.stream()
                .mapToLong(run -> Optional.ofNullable(run.outputTokens()).orElse(0))
                .sum();
        long totalTokens = runs.stream()
                .mapToLong(this::normalizeTotalTokens)
                .sum();
        double totalCostUsd = runs.stream()
                .map(AgentRunReadModel::costUsd)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .sum();

        if (result.getInputTokens() <= 0 && inputTokens > 0) {
            result.setInputTokens(inputTokens);
        }
        if (result.getOutputTokens() <= 0 && outputTokens > 0) {
            result.setOutputTokens(outputTokens);
        }
        if (result.getTotalTokens() <= 0 && totalTokens > 0) {
            result.setTotalTokens(totalTokens);
        }
        if (result.getTotalCostUsd() <= 0 && totalCostUsd > 0) {
            result.setTotalCostUsd(totalCostUsd);
        }
        if (result.getExecutionCount() <= 0) {
            result.setExecutionCount(runs.size());
        }
        if (result.getAvgCostPerExecution() <= 0 && result.getExecutionCount() > 0) {
            result.setAvgCostPerExecution(result.getTotalCostUsd() / result.getExecutionCount());
        }
        if (result.getInputCostPer1k() <= 0) {
            result.setInputCostPer1k(inputCostPer1kDefault);
        }
        if (result.getOutputCostPer1k() <= 0) {
            result.setOutputCostPer1k(outputCostPer1kDefault);
        }
        if (result.getPeriodStart() == null) {
            result.setPeriodStart(start);
        }
        if (result.getPeriodEnd() == null) {
            result.setPeriodEnd(end);
        }
        if (result.getCostByAgent() == null || result.getCostByAgent().isEmpty()) {
            result.setCostByAgent(buildAgentCostBreakdownFallback(runs, result.getTotalCostUsd(), result.getTotalTokens()));
        }
        if (result.getCostByModel() == null || result.getCostByModel().isEmpty()) {
            result.setCostByModel(buildCostByModelFallback(runs));
        }
        if (result.getDailyCosts() == null || result.getDailyCosts().isEmpty()
                || shouldReplaceCostBuckets(result.getDailyCosts(), granularity)) {
            result.setDailyCosts(buildDailyCostsFallback(runs, granularity));
        }
        return result;
    }

    private Map<String, AgentMetricsSummary.ModelMetrics> buildModelMetricsFallback(List<AgentRunReadModel> runs) {
        Map<String, List<AgentRunReadModel>> byModel = runs.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        run -> run.modelName() != null && !run.modelName().isBlank() ? run.modelName() : "unknown",
                        LinkedHashMap::new,
                        java.util.stream.Collectors.toList()));

        Map<String, AgentMetricsSummary.ModelMetrics> result = new LinkedHashMap<>();
        byModel.forEach((model, modelRuns) -> {
            long modelTokens = modelRuns.stream().mapToLong(this::normalizeTotalTokens).sum();
            double modelCost = modelRuns.stream()
                    .map(AgentRunReadModel::costUsd)
                    .filter(Objects::nonNull)
                    .mapToDouble(Double::doubleValue)
                    .sum();
            double avgDuration = modelRuns.stream()
                    .map(AgentRunReadModel::durationMs)
                    .filter(Objects::nonNull)
                    .mapToLong(Long::longValue)
                    .average()
                    .orElse(0.0);

            result.put(model, AgentMetricsSummary.ModelMetrics.builder()
                    .modelName(model)
                    .executionCount(modelRuns.size())
                    .successfulExecutions(modelRuns.stream()
                            .filter(r -> "SUCCESS".equalsIgnoreCase(r.status()) || "COMPLETED".equalsIgnoreCase(r.status()))
                            .count())
                    .successRate(modelRuns.isEmpty() ? 0 : (double) modelRuns.stream()
                            .filter(r -> "SUCCESS".equalsIgnoreCase(r.status()) || "COMPLETED".equalsIgnoreCase(r.status()))
                            .count() / modelRuns.size() * 100)
                    .avgDurationMs(avgDuration)
                    .totalTokens(modelTokens)
                    .totalCostUsd(modelCost)
                    .costPer1kTokens(modelTokens > 0 ? modelCost / (modelTokens / 1000.0) : 0.0)
                    .build());
        });
        return result;
    }

    private List<CostMetricsDto.AgentCostBreakdown> buildAgentCostBreakdownFallback(
            List<AgentRunReadModel> runs,
            double totalCost,
            long totalTokens
    ) {
        Map<String, List<AgentRunReadModel>> byAgent = runs.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        run -> run.agentName() != null && !run.agentName().isBlank() ? run.agentName() : "unknown",
                        LinkedHashMap::new,
                        java.util.stream.Collectors.toList()));

        return byAgent.entrySet().stream()
                .map(entry -> {
                    List<AgentRunReadModel> agentRuns = entry.getValue();
                    double agentCost = agentRuns.stream()
                            .map(AgentRunReadModel::costUsd)
                            .filter(Objects::nonNull)
                            .mapToDouble(Double::doubleValue)
                            .sum();
                    long agentTokens = agentRuns.stream().mapToLong(this::normalizeTotalTokens).sum();
                    String level = agentRuns.stream()
                            .map(AgentRunReadModel::agentLevel)
                            .filter(Objects::nonNull)
                            .filter(s -> !s.isBlank())
                            .findFirst()
                            .orElse("UNKNOWN");
                    return CostMetricsDto.AgentCostBreakdown.builder()
                            .agentId(entry.getKey())
                            .agentName(entry.getKey())
                            .agentLevel(level)
                            .costUsd(agentCost)
                            .tokens(agentTokens)
                            .executionCount(agentRuns.size())
                            .percentage(totalCost > 0 ? (agentCost / totalCost) * 100.0 : (totalTokens > 0 ? (double) agentTokens / totalTokens * 100.0 : 0.0))
                            .build();
                })
                .sorted(Comparator.comparing(CostMetricsDto.AgentCostBreakdown::getCostUsd).reversed())
                .toList();
    }

    private Map<String, Double> buildCostByModelFallback(List<AgentRunReadModel> runs) {
        return runs.stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        run -> run.modelName() != null && !run.modelName().isBlank() ? run.modelName() : "unknown",
                        LinkedHashMap::new,
                        java.util.stream.Collectors.summingDouble(run -> Optional.ofNullable(run.costUsd()).orElse(0.0))));
    }

    private List<CostMetricsDto.DailyCost> buildDailyCostsFallback(List<AgentRunReadModel> runs, String granularity) {
        Map<Instant, List<AgentRunReadModel>> byBucket = runs.stream()
                .filter(run -> run.startedAt() != null)
                .collect(java.util.stream.Collectors.groupingBy(
                        run -> truncateToBucket(run.startedAt().toInstant(), granularity),
                        LinkedHashMap::new,
                        java.util.stream.Collectors.toList()));

        return byBucket.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    List<AgentRunReadModel> bucketRuns = entry.getValue();
                    long tokens = bucketRuns.stream().mapToLong(this::normalizeTotalTokens).sum();
                    double cost = bucketRuns.stream()
                            .map(AgentRunReadModel::costUsd)
                            .filter(Objects::nonNull)
                            .mapToDouble(Double::doubleValue)
                            .sum();
                    return CostMetricsDto.DailyCost.builder()
                            .date(entry.getKey())
                            .costUsd(cost)
                            .tokens(tokens)
                            .executions(bucketRuns.size())
                            .build();
                })
                .toList();
    }

    private Instant truncateToBucket(Instant timestamp, String granularity) {
        var zoned = timestamp.atZone(ZoneOffset.UTC);
        if ("hour".equalsIgnoreCase(granularity)) {
            return zoned.truncatedTo(ChronoUnit.HOURS).toInstant();
        }
        if ("week".equalsIgnoreCase(granularity)) {
            return zoned
                    .truncatedTo(ChronoUnit.DAYS)
                    .with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                    .toInstant();
        }
        return zoned.truncatedTo(ChronoUnit.DAYS).toInstant();
    }

    private long normalizeTotalTokens(AgentRunReadModel run) {
        if (run.totalTokens() != null) {
            return run.totalTokens();
        }
        return Optional.ofNullable(run.inputTokens()).orElse(0) + Optional.ofNullable(run.outputTokens()).orElse(0);
    }

    private Mono<LlmUsageFallback> loadLlmUsageFallback(Instant start, Instant end, String granularity) {
        if (databaseClient == null) {
            return Mono.just(LlmUsageFallback.empty());
        }
        String bucketSql = sqlBucketGranularity(granularity);

        Mono<LlmUsageFallback.TotalUsageRow> totalsMono = databaseClient.sql("""
                        SELECT
                            COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                            COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                            COALESCE(SUM(total_tokens), 0) AS total_tokens
                        FROM llm_usage_log
                        WHERE created_at >= :start
                          AND created_at <= :end
                        """)
                .bind("start", toOffset(start))
                .bind("end", toOffset(end))
                .map((row, metadata) -> new LlmUsageFallback.TotalUsageRow(
                        Optional.ofNullable(row.get("prompt_tokens", Number.class)).map(Number::longValue).orElse(0L),
                        Optional.ofNullable(row.get("completion_tokens", Number.class)).map(Number::longValue).orElse(0L),
                        Optional.ofNullable(row.get("total_tokens", Number.class)).map(Number::longValue).orElse(0L)))
                .one()
                .defaultIfEmpty(new LlmUsageFallback.TotalUsageRow(0L, 0L, 0L));

        Mono<List<LlmUsageFallback.DailyUsageRow>> dailyMono = databaseClient.sql("""
                        SELECT
                            date_trunc('%s', created_at) AS usage_bucket,
                            COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                            COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                            COALESCE(SUM(total_tokens), 0) AS total_tokens
                        FROM llm_usage_log
                        WHERE created_at >= :start
                          AND created_at <= :end
                        GROUP BY usage_bucket
                        ORDER BY usage_bucket
                        """.formatted(bucketSql))
                .bind("start", toOffset(start))
                .bind("end", toOffset(end))
                .map((row, metadata) -> new LlmUsageFallback.DailyUsageRow(
                        Optional.ofNullable(row.get("usage_bucket", OffsetDateTime.class)).map(OffsetDateTime::toInstant).orElse(start),
                        Optional.ofNullable(row.get("prompt_tokens", Number.class)).map(Number::longValue).orElse(0L),
                        Optional.ofNullable(row.get("completion_tokens", Number.class)).map(Number::longValue).orElse(0L),
                        Optional.ofNullable(row.get("total_tokens", Number.class)).map(Number::longValue).orElse(0L)))
                .all()
                .collectList();

        Mono<List<LlmUsageFallback.ModelUsageRow>> modelMono = databaseClient.sql("""
                        SELECT
                            model_name,
                            COALESCE(SUM(prompt_tokens), 0) AS prompt_tokens,
                            COALESCE(SUM(completion_tokens), 0) AS completion_tokens,
                            COALESCE(SUM(total_tokens), 0) AS total_tokens
                        FROM llm_usage_log
                        WHERE created_at >= :start
                          AND created_at <= :end
                        GROUP BY model_name
                        ORDER BY model_name
                        """)
                .bind("start", toOffset(start))
                .bind("end", toOffset(end))
                .map((row, metadata) -> new LlmUsageFallback.ModelUsageRow(
                        Optional.ofNullable(row.get("model_name", String.class)).orElse("unknown"),
                        Optional.ofNullable(row.get("prompt_tokens", Number.class)).map(Number::longValue).orElse(0L),
                        Optional.ofNullable(row.get("completion_tokens", Number.class)).map(Number::longValue).orElse(0L),
                        Optional.ofNullable(row.get("total_tokens", Number.class)).map(Number::longValue).orElse(0L)))
                .all()
                .collectList();

        return Mono.zip(totalsMono, dailyMono, modelMono)
                .map(tuple -> new LlmUsageFallback(tuple.getT1(), tuple.getT2(), tuple.getT3()));
    }

    private String sqlBucketGranularity(String granularity) {
        if ("hour".equalsIgnoreCase(granularity)) {
            return "hour";
        }
        if ("week".equalsIgnoreCase(granularity)) {
            return "week";
        }
        return "day";
    }

    private CostMetricsDto applyLlmUsageFallback(
            CostMetricsDto costMetrics,
            LlmUsageFallback llmUsageFallback,
            List<AgentRunReadModel> runs,
            UUID projectId,
            String granularity
    ) {
        if (projectId != null || llmUsageFallback == null || llmUsageFallback.totalTokens() <= 0) {
            return costMetrics;
        }

        CostMetricsDto result = costMetrics != null ? costMetrics : CostMetricsDto.builder().build();
        double inputRate = result.getInputCostPer1k() > 0 ? result.getInputCostPer1k() : inputCostPer1kDefault;
        double outputRate = result.getOutputCostPer1k() > 0 ? result.getOutputCostPer1k() : outputCostPer1kDefault;
        double fallbackTotalCost = llmUsageFallback.totalPromptTokens() / 1000.0 * inputRate
                + llmUsageFallback.totalCompletionTokens() / 1000.0 * outputRate;
        if (result.getInputCostPer1k() <= 0) {
            result.setInputCostPer1k(inputRate);
        }
        if (result.getOutputCostPer1k() <= 0) {
            result.setOutputCostPer1k(outputRate);
        }

        if (result.getInputTokens() <= 0 && llmUsageFallback.totalPromptTokens() > 0) {
            result.setInputTokens(llmUsageFallback.totalPromptTokens());
        }
        if (result.getOutputTokens() <= 0 && llmUsageFallback.totalCompletionTokens() > 0) {
            result.setOutputTokens(llmUsageFallback.totalCompletionTokens());
        }
        if (result.getTotalTokens() <= 0 && llmUsageFallback.totalTokens() > 0) {
            result.setTotalTokens(llmUsageFallback.totalTokens());
        }
        if (result.getTotalCostUsd() <= 0 && fallbackTotalCost > 0) {
            result.setTotalCostUsd(fallbackTotalCost);
        }
        if (result.getExecutionCount() <= 0 && runs != null && !runs.isEmpty()) {
            result.setExecutionCount(runs.size());
        }
        if (result.getAvgCostPerExecution() <= 0 && result.getExecutionCount() > 0) {
            result.setAvgCostPerExecution(result.getTotalCostUsd() / result.getExecutionCount());
        }

        if ((isEmptyOrZero(result.getDailyCosts()) || shouldReplaceCostBuckets(result.getDailyCosts(), granularity))
                && !llmUsageFallback.dailyUsage().isEmpty()) {
            result.setDailyCosts(llmUsageFallback.dailyUsage().stream()
                    .map(day -> CostMetricsDto.DailyCost.builder()
                            .date(day.day())
                            .costUsd(day.promptTokens() / 1000.0 * inputRate + day.completionTokens() / 1000.0 * outputRate)
                            .tokens(day.totalTokens())
                            .executions(0)
                            .build())
                    .toList());
        }

        if ((result.getCostByModel() == null || result.getCostByModel().values().stream().mapToDouble(Double::doubleValue).sum() <= 0)
                && !llmUsageFallback.modelUsage().isEmpty()) {
            result.setCostByModel(llmUsageFallback.modelUsage().stream()
                    .collect(Collectors.toMap(
                            LlmUsageFallback.ModelUsageRow::modelName,
                            model -> model.promptTokens() / 1000.0 * inputRate + model.completionTokens() / 1000.0 * outputRate,
                            Double::sum,
                            LinkedHashMap::new)));
        }

        if ((result.getCostByAgent() == null || result.getCostByAgent().stream().mapToDouble(CostMetricsDto.AgentCostBreakdown::getCostUsd).sum() <= 0)
                && runs != null && !runs.isEmpty()) {
            Map<String, List<AgentRunReadModel>> byAgent = runs.stream()
                    .collect(Collectors.groupingBy(
                            run -> run.agentName() != null && !run.agentName().isBlank() ? run.agentName() : "unknown",
                            LinkedHashMap::new,
                            Collectors.toList()));
            int totalExecutions = Math.max(1, runs.size());
            result.setCostByAgent(byAgent.entrySet().stream()
                    .map(entry -> {
                        List<AgentRunReadModel> agentRuns = entry.getValue();
                        double ratio = (double) agentRuns.size() / totalExecutions;
                        return CostMetricsDto.AgentCostBreakdown.builder()
                                .agentId(entry.getKey())
                                .agentName(entry.getKey())
                                .agentLevel(agentRuns.stream().map(AgentRunReadModel::agentLevel).filter(Objects::nonNull).findFirst().orElse("UNKNOWN"))
                                .costUsd(result.getTotalCostUsd() * ratio)
                                .tokens(Math.round(result.getTotalTokens() * ratio))
                                .executionCount(agentRuns.size())
                                .percentage(ratio * 100.0)
                                .build();
                    })
                    .toList());
        }

        return result;
    }

    private boolean isEmptyOrZero(List<CostMetricsDto.DailyCost> dailyCosts) {
        return dailyCosts == null
                || dailyCosts.isEmpty()
                || dailyCosts.stream().allMatch(day -> day == null || day.getCostUsd() <= 0);
    }

    private boolean shouldReplaceCostBuckets(List<CostMetricsDto.DailyCost> dailyCosts, String granularity) {
        if (!"hour".equalsIgnoreCase(granularity) || dailyCosts == null || dailyCosts.size() < 2) {
            return false;
        }

        List<Instant> instants = dailyCosts.stream()
                .map(CostMetricsDto.DailyCost::getDate)
                .filter(Objects::nonNull)
                .sorted()
                .toList();
        if (instants.size() < 2) {
            return false;
        }

        long spanHours = ChronoUnit.HOURS.between(instants.get(0), instants.get(instants.size() - 1));
        long distinctHoursOfDay = instants.stream()
                .map(instant -> instant.atZone(ZoneOffset.UTC).getHour())
                .distinct()
                .count();
        return spanHours >= 24 && distinctHoursOfDay == 1;
    }

    private List<CostPerformanceDashboardResponse.AgentRunRowDto> enrichMissingRunMetadata(
            List<CostPerformanceDashboardResponse.AgentRunRowDto> runs
    ) {
        var definitionMap = agentRegistryService.getDefinitionMap();
        var normalizedDefinitionMap = definitionMap.entrySet().stream()
                .filter(entry -> entry.getKey() != null)
                .collect(java.util.stream.Collectors.toMap(
                        entry -> entry.getKey().trim().toLowerCase(Locale.ROOT),
                        Map.Entry::getValue,
                        (left, right) -> left
                ));
        return runs.stream()
                .map(run -> {
                    String resolvedLevel = run.agentLevel();
                    if ((resolvedLevel == null || resolvedLevel.isBlank()) && run.agentName() != null) {
                        var definition = definitionMap.get(run.agentName());
                        if (definition == null) {
                            definition = normalizedDefinitionMap.get(run.agentName().trim().toLowerCase(Locale.ROOT));
                        }
                        if (definition != null && definition.level() != null) {
                            resolvedLevel = definition.level().name();
                        }
                    }

                    String resolvedModel = (run.modelName() == null || run.modelName().isBlank())
                            ? defaultModelName
                            : run.modelName();

                    if (Objects.equals(resolvedLevel, run.agentLevel()) && Objects.equals(resolvedModel, run.modelName())) {
                        return run;
                    }

                    return CostPerformanceDashboardResponse.AgentRunRowDto.builder()
                            .runId(run.runId())
                            .startedAt(run.startedAt())
                            .agentName(run.agentName())
                            .agentLevel(resolvedLevel)
                            .modelName(resolvedModel)
                            .status(run.status())
                            .durationMs(run.durationMs())
                            .costUsd(run.costUsd())
                            .totalTokens(run.totalTokens())
                            .inputTokens(run.inputTokens())
                            .outputTokens(run.outputTokens())
                            .retryCount(run.retryCount())
                            .verdict(run.verdict())
                            .baselineCostDeltaPercent(run.baselineCostDeltaPercent())
                            .build();
                })
                .toList();
    }

    private List<AgentRunReadModel> enrichRunReadModelsWithRegistry(List<AgentRunReadModel> runs) {
        if (runs == null || runs.isEmpty()) {
            return List.of();
        }

        var definitionMap = agentRegistryService.getDefinitionMap();
        var normalizedDefinitionMap = definitionMap.entrySet().stream()
                .filter(entry -> entry.getKey() != null)
                .collect(java.util.stream.Collectors.toMap(
                        entry -> entry.getKey().trim().toLowerCase(Locale.ROOT),
                        Map.Entry::getValue,
                        (left, right) -> left
                ));
        return runs.stream()
                .map(run -> {
                    String resolvedLevel = run.agentLevel();
                    if ((resolvedLevel == null || resolvedLevel.isBlank()) && run.agentName() != null) {
                        var definition = definitionMap.get(run.agentName());
                        if (definition == null) {
                            definition = normalizedDefinitionMap.get(run.agentName().trim().toLowerCase(Locale.ROOT));
                        }
                        if (definition != null && definition.level() != null) {
                            resolvedLevel = definition.level().name();
                        }
                    }

                    String resolvedModel = run.modelName();
                    if ((resolvedModel == null || resolvedModel.isBlank()) && defaultModelName != null && !defaultModelName.isBlank()) {
                        resolvedModel = defaultModelName;
                    }

                    if (Objects.equals(resolvedLevel, run.agentLevel()) && Objects.equals(resolvedModel, run.modelName())) {
                        return run;
                    }

                    return AgentRunReadModel.builder()
                            .id(run.id())
                            .agentName(run.agentName())
                            .agentLevel(resolvedLevel)
                            .status(run.status())
                            .durationMs(run.durationMs())
                            .startedAt(run.startedAt())
                            .modelName(resolvedModel)
                            .costUsd(run.costUsd())
                            .totalTokens(run.totalTokens())
                            .inputTokens(run.inputTokens())
                            .outputTokens(run.outputTokens())
                            .retryCount(run.retryCount())
                            .verdict(run.verdict())
                            .baselineCostDeltaPercent(run.baselineCostDeltaPercent())
                            .build();
                })
                .toList();
    }

    private record LlmUsageFallback(
            long totalPromptTokens,
            long totalCompletionTokens,
            long totalTokens,
            List<DailyUsageRow> dailyUsage,
            List<ModelUsageRow> modelUsage
    ) {
        private LlmUsageFallback(TotalUsageRow totals, List<DailyUsageRow> dailyUsage, List<ModelUsageRow> modelUsage) {
            this(
                    totals.promptTokens(),
                    totals.completionTokens(),
                    totals.totalTokens(),
                    dailyUsage != null ? dailyUsage : List.of(),
                    modelUsage != null ? modelUsage : List.of()
            );
        }

        private static LlmUsageFallback empty() {
            return new LlmUsageFallback(0L, 0L, 0L, List.of(), List.of());
        }

        private record TotalUsageRow(long promptTokens, long completionTokens, long totalTokens) {
        }

        private record DailyUsageRow(Instant day, long promptTokens, long completionTokens, long totalTokens) {
        }

        private record ModelUsageRow(String modelName, long promptTokens, long completionTokens, long totalTokens) {
        }
    }
}
