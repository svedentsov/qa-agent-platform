package com.svedentsov.qa.agentops.application.mapper;

import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.CostMetricsDto;
import com.svedentsov.qa.agent.history.AgentExecutionHistory;
import com.svedentsov.qa.agentops.api.dto.response.CostPerformanceDashboardResponse;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class ObservabilityResponseMapper {
    private static final double DEFAULT_INPUT_COST_PER_1K = 0.001;
    private static final double DEFAULT_OUTPUT_COST_PER_1K = 0.003;
    private static final List<String> DEFAULT_GROUP_ORDER = List.of("L6", "L5", "L4", "L3", "L2", "UNKNOWN");

    public List<CostPerformanceDashboardResponse.KpiCardDto> buildKpis(
            AgentMetricsSummary summary,
            CostMetricsDto costMetrics,
            AgentMetricsSummary compareSummary,
            CostMetricsDto compareCostMetrics
    ) {
        double totalCost = costMetrics.getTotalCostUsd();
        double avgCostPerExecution = costMetrics.getAvgCostPerExecution();
        double totalTokens = costMetrics.getTotalTokens();
        double avgLatencySec = summary.getAvgDurationMs() / 1000.0;
        double successRate = summary.getSuccessRate();
        long failedExecutions = summary.getFailedExecutions();
        long executions = Math.max(summary.getTotalExecutions(), costMetrics.getExecutionCount());
        long successfulExecutions = summary.getSuccessfulExecutions();

        return List.of(
                kpi("total_cost", "Общая стоимость", totalCost, formatUsd(totalCost), "USD",
                        formatCount(executions, "запусков"),
                        deltaPercent(totalCost, compareCostMetrics.getTotalCostUsd())),
                kpi("avg_cost", "Стоимость за запуск", avgCostPerExecution, formatUsd(avgCostPerExecution), "USD",
                        formatCompact(totalTokens) + " токенов",
                        deltaPercent(avgCostPerExecution, compareCostMetrics.getAvgCostPerExecution())),
                kpi("total_tokens", "Всего токенов", totalTokens, formatCompact(totalTokens), "tokens",
                        formatCompact(costMetrics.getInputTokens()) + " вход / " + formatCompact(costMetrics.getOutputTokens()) + " выход",
                        deltaPercent(totalTokens, compareCostMetrics.getTotalTokens())),
                kpi("input_tokens", "Входные токены", costMetrics.getInputTokens(), formatCompact(costMetrics.getInputTokens()), "tokens",
                        formatUsd(costMetrics.getInputCostPer1k()) + " за 1K",
                        deltaPercent(costMetrics.getInputTokens(), compareCostMetrics.getInputTokens())),
                kpi("output_tokens", "Выходные токены", costMetrics.getOutputTokens(), formatCompact(costMetrics.getOutputTokens()), "tokens",
                        formatUsd(costMetrics.getOutputCostPer1k()) + " за 1K",
                        deltaPercent(costMetrics.getOutputTokens(), compareCostMetrics.getOutputTokens())),
                kpi("avg_latency", "Средняя задержка", avgLatencySec, String.format(Locale.US, "%.2fs", avgLatencySec), "seconds",
                        formatCount(executions, "запусков"),
                        deltaPercent(avgLatencySec, compareSummary.getAvgDurationMs() / 1000.0)),
                kpi("success_rate", "Успех", successRate, String.format(Locale.US, "%.1f%%", successRate), "percent",
                        formatCount(successfulExecutions, "успешных") + " из " + formatCompact(executions),
                        deltaPercent(successRate, compareSummary.getSuccessRate())),
                kpi("failed_exec", "Нарушения SLA", failedExecutions, String.valueOf(failedExecutions), "count",
                        formatCount(failedExecutions, "ошибок"),
                        deltaPercent(failedExecutions, compareSummary.getFailedExecutions()))
        );
    }

    public List<CostPerformanceDashboardResponse.TrendPointDto> mapCostTrend(CostMetricsDto costMetrics, String granularity) {
        if (costMetrics.getDailyCosts() == null) {
            return List.of();
        }

        Map<Instant, List<CostMetricsDto.DailyCost>> grouped = costMetrics.getDailyCosts().stream()
                .filter(day -> day.getDate() != null)
                .collect(Collectors.groupingBy(
                        day -> truncateByGranularity(day.getDate(), granularity),
                        TreeMap::new,
                        Collectors.toList()
                ));

        return grouped.entrySet().stream()
                .map(entry -> CostPerformanceDashboardResponse.TrendPointDto.builder()
                        .timestamp(entry.getKey())
                        .value(entry.getValue().stream().mapToDouble(CostMetricsDto.DailyCost::getCostUsd).sum())
                        .secondaryValue((double) entry.getValue().stream().mapToInt(CostMetricsDto.DailyCost::getExecutions).sum())
                        .compareValue(null)
                        .build())
                .toList();
    }

    public List<CostPerformanceDashboardResponse.TrendPointDto> mapLatencyTrend(
            List<AgentExecutionHistory> histories,
            String granularity
    ) {
        if (histories.isEmpty()) {
            return List.of();
        }

        Map<Instant, List<Long>> grouped = histories.stream()
                .filter(h -> h.getStartedAt() != null && h.getDurationMs() != null)
                .collect(Collectors.groupingBy(
                        h -> truncateByGranularity(h.getStartedAt().toInstant(), granularity),
                        LinkedHashMap::new,
                        Collectors.mapping(AgentExecutionHistory::getDurationMs, Collectors.toList())
                ));

        return grouped.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    List<Long> durations = entry.getValue();
                    double avgSec = durations.stream().mapToLong(Long::longValue).average().orElse(0.0) / 1000.0;
                    double p95Sec = percentile95(durations) / 1000.0;
                    return CostPerformanceDashboardResponse.TrendPointDto.builder()
                            .timestamp(entry.getKey())
                            .value(avgSec)
                            .secondaryValue(p95Sec)
                            .compareValue(null)
                            .build();
                })
                .toList();
    }

    public List<CostPerformanceDashboardResponse.AgentGroupCostDto> mapAgentGroupCosts(CostMetricsDto costMetrics) {
        if (costMetrics.getCostByAgent() == null) {
            return List.of();
        }

        Map<String, List<CostMetricsDto.AgentCostBreakdown>> byGroup = costMetrics.getCostByAgent().stream()
                .collect(Collectors.groupingBy(this::resolveGroupLabel));

        return byGroup.entrySet().stream()
                .map(entry -> CostPerformanceDashboardResponse.AgentGroupCostDto.builder()
                        .group(entry.getKey())
                        .totalCostUsd(entry.getValue().stream().mapToDouble(CostMetricsDto.AgentCostBreakdown::getCostUsd).sum())
                        .executions(entry.getValue().stream().mapToInt(CostMetricsDto.AgentCostBreakdown::getExecutionCount).sum())
                        .totalTokens(entry.getValue().stream().mapToLong(CostMetricsDto.AgentCostBreakdown::getTokens).sum())
                        .build())
                .sorted(Comparator.comparing(CostPerformanceDashboardResponse.AgentGroupCostDto::group, this::compareGroupLabels))
                .toList();
    }

    public List<CostPerformanceDashboardResponse.AgentGroupCostDto> mapAgentGroupCosts(List<AgentRunReadModel> runs) {
        if (runs == null || runs.isEmpty()) {
            return List.of();
        }

        Map<String, List<AgentRunReadModel>> byGroup = runs.stream()
                .collect(Collectors.groupingBy(this::resolveGroupLabel));

        return byGroup.entrySet().stream()
                .map(entry -> CostPerformanceDashboardResponse.AgentGroupCostDto.builder()
                        .group(entry.getKey())
                        .totalCostUsd(entry.getValue().stream().mapToDouble(this::resolveRunCostUsd).sum())
                        .executions(entry.getValue().size())
                        .totalTokens(entry.getValue().stream().mapToLong(this::resolveTotalTokens).sum())
                        .build())
                .sorted(Comparator.comparing(CostPerformanceDashboardResponse.AgentGroupCostDto::group, this::compareGroupLabels))
                .toList();
    }

    public List<CostPerformanceDashboardResponse.AgentGroupCostTrendDto> mapAgentGroupCostTrend(
            List<AgentRunReadModel> runs,
            Instant start,
            Instant end,
            String granularity
    ) {
        if (start == null || end == null || start.isAfter(end)) {
            return List.of();
        }

        List<AgentRunReadModel> sourceRuns = runs == null ? List.of() : runs;
        Set<String> observedGroups = sourceRuns.stream()
                .map(this::resolveGroupLabel)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> groupOrder = buildGroupOrder(observedGroups);

        Map<Instant, Map<String, Double>> grouped = sourceRuns.stream()
                .filter(run -> run.startedAt() != null)
                .collect(Collectors.groupingBy(
                        run -> truncateByGranularity(run.startedAt().toInstant(), granularity),
                        TreeMap::new,
                        Collectors.groupingBy(
                                this::resolveGroupLabel,
                                Collectors.summingDouble(this::resolveRunCostUsd)
                        )
                ));

        List<Instant> buckets = buildTimeBuckets(start, end, granularity);
        return buckets.stream()
                .map(bucket -> {
                    Map<String, Double> bucketValues = new LinkedHashMap<>();
                    Map<String, Double> rawBucket = grouped.getOrDefault(bucket, Map.of());
                    double total = 0.0;
                    for (String group : groupOrder) {
                        double value = rawBucket.getOrDefault(group, 0.0);
                        bucketValues.put(group, value);
                        total += value;
                    }
                    return CostPerformanceDashboardResponse.AgentGroupCostTrendDto.builder()
                            .timestamp(bucket)
                            .groupCosts(bucketValues)
                            .totalCostUsd(total)
                            .build();
                })
                .toList();
    }

    public List<CostPerformanceDashboardResponse.ModelComparisonRowDto> mapModelComparison(
            AgentMetricsSummary summary,
            List<AgentRunReadModel> runs
    ) {
        if (summary.getModelMetrics() == null) {
            return List.of();
        }

        Map<String, long[]> tokensByModel = runs.stream()
                .filter(run -> run.modelName() != null && !run.modelName().isBlank())
                .collect(Collectors.toMap(
                        AgentRunReadModel::modelName,
                        run -> new long[]{
                                Optional.ofNullable(run.inputTokens()).orElse(0),
                                Optional.ofNullable(run.outputTokens()).orElse(0)
                        },
                        (left, right) -> new long[]{left[0] + right[0], left[1] + right[1]}
                ));

        return summary.getModelMetrics().values().stream()
                .map(model -> {
                    long totalTokens = model.getTotalTokens();
                    long[] tokenSplit = tokensByModel.get(model.getModelName());
                    long inputTokens = tokenSplit != null ? tokenSplit[0] : Math.round(totalTokens * 0.5);
                    long outputTokens = tokenSplit != null ? tokenSplit[1] : Math.max(0, totalTokens - inputTokens);
                    if (tokenSplit != null && inputTokens + outputTokens == 0 && totalTokens > 0) {
                        inputTokens = Math.round(totalTokens * 0.5);
                        outputTokens = Math.max(0, totalTokens - inputTokens);
                    }
                    return CostPerformanceDashboardResponse.ModelComparisonRowDto.builder()
                            .modelName(model.getModelName())
                            .executions(model.getExecutionCount())
                            .successRate(model.getSuccessRate())
                            .totalCostUsd(model.getTotalCostUsd())
                            .costPerExecutionUsd(model.getExecutionCount() > 0 ? model.getTotalCostUsd() / model.getExecutionCount() : 0.0)
                            .totalTokens(totalTokens)
                            .inputTokens(inputTokens)
                            .outputTokens(outputTokens)
                            .avgLatencySec(model.getAvgDurationMs() / 1000.0)
                            .build();
                })
                .sorted(Comparator.comparing(CostPerformanceDashboardResponse.ModelComparisonRowDto::totalCostUsd).reversed())
                .toList();
    }

    public List<CostPerformanceDashboardResponse.AgentRunRowDto> mapRunsFromReadModel(List<AgentRunReadModel> runs, int limit) {
        List<RunMetrics> normalizedMetrics = runs.stream()
                .map(this::normalizeRunMetrics)
                .toList();

        double baselineCost = normalizedMetrics.stream()
                .map(RunMetrics::costUsd)
                .filter(Objects::nonNull)
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0.0);

        return normalizedMetrics.stream()
                .sorted(Comparator.comparing(RunMetrics::startedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .map(metrics -> {
                    AgentRunReadModel r = metrics.source();
                    Double delta = r.baselineCostDeltaPercent();
                    if (delta == null && metrics.costUsd() != null && baselineCost > 0) {
                        delta = ((metrics.costUsd() - baselineCost) / baselineCost) * 100.0;
                    }

                    String verdict = r.verdict() != null && !r.verdict().isBlank()
                            ? r.verdict()
                            : mapVerdictFromStatus(r.status());

                    return CostPerformanceDashboardResponse.AgentRunRowDto.builder()
                            .runId(r.id() != null ? r.id().toString() : null)
                            .startedAt(r.startedAt() != null ? r.startedAt().toInstant() : null)
                            .agentName(r.agentName())
                            .agentLevel(r.agentLevel())
                            .modelName(r.modelName())
                            .status(r.status() != null ? r.status() : "UNKNOWN")
                            .durationMs(r.durationMs())
                            .costUsd(metrics.costUsd())
                            .totalTokens(metrics.totalTokens())
                            .inputTokens(metrics.inputTokens())
                            .outputTokens(metrics.outputTokens())
                            .retryCount(r.retryCount())
                            .verdict(verdict)
                            .baselineCostDeltaPercent(delta)
                            .build();
                })
                .toList();
    }

    private RunMetrics normalizeRunMetrics(AgentRunReadModel run) {
        Integer totalTokens = run.totalTokens();
        Integer inputTokens = run.inputTokens();
        Integer outputTokens = run.outputTokens();

        if (totalTokens == null && (inputTokens != null || outputTokens != null)) {
            totalTokens = (inputTokens != null ? inputTokens : 0) + (outputTokens != null ? outputTokens : 0);
        }
        if (totalTokens != null && (inputTokens == null || outputTokens == null)) {
            int fallbackInput = Math.round(totalTokens * 0.5f);
            int fallbackOutput = Math.max(0, totalTokens - fallbackInput);
            inputTokens = inputTokens != null ? inputTokens : fallbackInput;
            outputTokens = outputTokens != null ? outputTokens : fallbackOutput;
        }

        Double costUsd = run.costUsd();
        if (costUsd == null && inputTokens != null && outputTokens != null) {
            costUsd = (inputTokens / 1000.0) * DEFAULT_INPUT_COST_PER_1K
                    + (outputTokens / 1000.0) * DEFAULT_OUTPUT_COST_PER_1K;
        }

        return new RunMetrics(run, inputTokens, outputTokens, totalTokens, costUsd);
    }

    private String resolveGroupLabel(AgentRunReadModel run) {
        String source = Optional.ofNullable(run.agentLevel())
                .filter(value -> !value.isBlank())
                .orElse(run.agentName());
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

    private String resolveGroupLabel(CostMetricsDto.AgentCostBreakdown item) {
        String source = Optional.ofNullable(item.getAgentLevel())
                .filter(value -> !value.isBlank())
                .orElse(item.getAgentName());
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

    private long resolveTotalTokens(AgentRunReadModel run) {
        if (run.totalTokens() != null) {
            return run.totalTokens();
        }
        return Optional.ofNullable(run.inputTokens()).orElse(0) + Optional.ofNullable(run.outputTokens()).orElse(0);
    }

    private double resolveRunCostUsd(AgentRunReadModel run) {
        if (run.costUsd() != null) {
            return run.costUsd();
        }
        int input = Optional.ofNullable(run.inputTokens()).orElse(0);
        int output = Optional.ofNullable(run.outputTokens()).orElse(0);
        return (input / 1000.0) * DEFAULT_INPUT_COST_PER_1K + (output / 1000.0) * DEFAULT_OUTPUT_COST_PER_1K;
    }

    private List<String> buildGroupOrder(Set<String> observedGroups) {
        if (observedGroups == null || observedGroups.isEmpty()) {
            return List.of("L6", "L5", "L4", "L3", "L2");
        }
        List<String> sorted = new ArrayList<>(observedGroups);
        sorted.sort(this::compareGroupLabels);
        return sorted;
    }

    private int compareGroupLabels(String left, String right) {
        int leftIndex = DEFAULT_GROUP_ORDER.indexOf(left);
        int rightIndex = DEFAULT_GROUP_ORDER.indexOf(right);
        if (leftIndex >= 0 && rightIndex >= 0) {
            return Integer.compare(leftIndex, rightIndex);
        }
        if (leftIndex >= 0) {
            return -1;
        }
        if (rightIndex >= 0) {
            return 1;
        }
        return String.CASE_INSENSITIVE_ORDER.compare(left, right);
    }

    private Instant truncateByGranularity(Instant timestamp, String granularity) {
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

    private List<Instant> buildTimeBuckets(Instant start, Instant end, String granularity) {
        Instant bucketStart = truncateByGranularity(start, granularity);
        Instant bucketEnd = truncateByGranularity(end, granularity);
        List<Instant> buckets = new ArrayList<>();
        Instant cursor = bucketStart;

        while (!cursor.isAfter(bucketEnd)) {
            buckets.add(cursor);
            if ("hour".equalsIgnoreCase(granularity)) {
                cursor = cursor.plus(1, ChronoUnit.HOURS);
            } else if ("week".equalsIgnoreCase(granularity)) {
                cursor = cursor.plus(7, ChronoUnit.DAYS);
            } else {
                cursor = cursor.plus(1, ChronoUnit.DAYS);
            }
        }

        return buckets;
    }

    public CostPerformanceDashboardResponse.EfficiencyIndexDto buildEfficiencyIndex(
            AgentMetricsSummary summary,
            CostMetricsDto costMetrics,
            CostMetricsDto compareCostMetrics
    ) {
        Double trendDelta = deltaPercent(costMetrics.getTotalCostUsd(), compareCostMetrics.getTotalCostUsd());
        double trend = trendDelta != null ? trendDelta : 0.0;
        int costScore = clampToScore(100 - (int) Math.round(Math.max(0, trend)));
        int performanceScore = clampToScore(100 - (int) Math.round(summary.getAvgDurationMs() / 100.0));
        int reliabilityScore = clampToScore((int) Math.round(summary.getSuccessRate()));

        int total = clampToScore((int) Math.round(costScore * 0.35 + performanceScore * 0.35 + reliabilityScore * 0.30));
        String verdict = total >= 80 ? "Хорошо" : total >= 60 ? "Стабильно" : "Требует улучшений";

        return CostPerformanceDashboardResponse.EfficiencyIndexDto.builder()
                .totalScore(total)
                .costScore(costScore)
                .performanceScore(performanceScore)
                .reliabilityScore(reliabilityScore)
                .verdict(verdict)
                .build();
    }

    private CostPerformanceDashboardResponse.KpiCardDto kpi(
            String key,
            String title,
            double value,
            String formattedValue,
            String unit,
            String secondaryValue,
            Double deltaPercent
    ) {
        String direction = deltaPercent == null ? "stable" : deltaPercent > 0 ? "up" : deltaPercent < 0 ? "down" : "stable";
        return CostPerformanceDashboardResponse.KpiCardDto.builder()
                .key(key)
                .title(title)
                .value(value)
                .formattedValue(formattedValue)
                .unit(unit)
                .secondaryValue(secondaryValue)
                .secondaryLabel(null)
                .deltaPercent(deltaPercent)
                .deltaDirection(direction)
                .build();
    }

    private Double deltaPercent(double current, double previous) {
        if (previous == 0) {
            return null;
        }
        return ((current - previous) / previous) * 100.0;
    }

    private String formatUsd(double value) {
        return String.format(Locale.US, "$%,.2f", value);
    }

    private String formatCompact(double value) {
        if (value >= 1_000_000_000) {
            return String.format(Locale.US, "%.2fB", value / 1_000_000_000.0);
        }
        if (value >= 1_000_000) {
            return String.format(Locale.US, "%.2fM", value / 1_000_000.0);
        }
        if (value >= 1_000) {
            return String.format(Locale.US, "%.1fK", value / 1_000.0);
        }
        return String.format(Locale.US, "%.0f", value);
    }

    private String formatCount(long value, String unit) {
        return formatCompact(value) + " " + unit;
    }

    private long percentile95(List<Long> values) {
        if (values.isEmpty()) {
            return 0;
        }
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int index = (int) Math.ceil(sorted.size() * 0.95) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }

    private int clampToScore(int value) {
        return Math.max(0, Math.min(100, value));
    }

    private String mapVerdictFromStatus(String status) {
        if (status == null) {
            return "REVIEW";
        }
        String normalized = status.toLowerCase(Locale.ROOT);
        if (normalized.contains("success")) {
            return "ACCEPT";
        }
        if (normalized.contains("fail") || normalized.contains("error") || normalized.contains("reject")) {
            return "REJECT";
        }
        if (normalized.contains("partial") || normalized.contains("warning")) {
            return "PARTIAL";
        }
        return "REVIEW";
    }

    private record RunMetrics(
            AgentRunReadModel source,
            Integer inputTokens,
            Integer outputTokens,
            Integer totalTokens,
            Double costUsd
    ) {
        private OffsetDateTime startedAt() {
            return source.startedAt();
        }
    }
}
