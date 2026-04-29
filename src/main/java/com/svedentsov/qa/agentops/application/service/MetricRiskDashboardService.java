package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.MetricRiskDashboardResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metricrelations.entity.AgentOpsMetricRelation;
import com.svedentsov.qa.agentops.domain.metricrelations.repository.AgentOpsMetricRelationRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.MetricRiskDashboardReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.MetricRiskDashboardReadRepository.MetricResultRow;
import com.svedentsov.qa.agentops.domain.metrics.repository.MetricRiskDashboardReadRepository.SourceSignalRow;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class MetricRiskDashboardService {

    private static final int LOAD_LIMIT = 10_000;
    private static final List<String> LOWER_IS_BETTER_DIRECTIONS = List.of("lower_is_better", "boolean_pass");

    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository groupRepository;
    private final AgentOpsMetricRelationRepository relationRepository;
    private final MetricRiskDashboardReadRepository readRepository;
    private final AgentOpsJsonService jsonService;

    public Mono<MetricRiskDashboardResponse> getDashboard(
            String metricCode,
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd,
            String agentName,
            String agentLevel,
            String scenarioPackageCode,
            String environment,
            int limit
    ) {
        if (metricCode == null || metricCode.isBlank()) {
            return Mono.error(new IllegalArgumentException("metricCode is required"));
        }
        String normalizedMetricCode = normalizeCode(metricCode);
        Periods periods = resolvePeriods(start, end, compareStart, compareEnd);
        int resolvedLimit = Math.max(limit, 1);

        Mono<AgentOpsMetricDefinition> metricMono = metricDefinitionRepository.findByCode(normalizedMetricCode)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + normalizedMetricCode)));
        Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = groupRepository.findAllByOrderBySortOrderAsc()
                .collectMap(AgentOpsMetricGroup::getId, Function.identity(), LinkedHashMap::new);
        Mono<List<AgentOpsMetricDefinition>> metricDefinitionsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc().collectList();
        Mono<List<AgentOpsMetricRelation>> metricRelationsMono = relationRepository.findActiveOrdered().collectList();
        Mono<List<MetricResultRow>> currentRowsMono = readRepository.findMetricResults(
                normalizedMetricCode,
                projectId,
                modelVersionId,
                agentName,
                agentLevel,
                scenarioPackageCode,
                environment,
                toOffset(periods.start()),
                toOffset(periods.end()),
                LOAD_LIMIT
        ).collectList();
        Mono<List<MetricResultRow>> baselineRowsMono = readRepository.findMetricResults(
                normalizedMetricCode,
                projectId,
                modelVersionId,
                agentName,
                agentLevel,
                scenarioPackageCode,
                environment,
                toOffset(periods.compareStart()),
                toOffset(periods.compareEnd()),
                LOAD_LIMIT
        ).collectList();
        Mono<List<SourceSignalRow>> sourceSignalsMono = readRepository.findSourceSignals(normalizedMetricCode).collectList();

        return Mono.zip(metricMono, groupsMono, metricDefinitionsMono, metricRelationsMono)
                .flatMap(meta -> {
                    AgentOpsMetricDefinition metric = meta.getT1();
                    List<AgentOpsMetricDefinition> allMetrics = meta.getT3();
                    List<String> relatedMetricCodes = relatedMetricCodes(metric, allMetrics, meta.getT4());
                    Mono<Map<String, List<MetricResultRow>>> currentRelatedRowsMono = findRowsByMetricCode(
                            relatedMetricCodes,
                            projectId,
                            modelVersionId,
                            agentName,
                            agentLevel,
                            scenarioPackageCode,
                            environment,
                            periods.start(),
                            periods.end()
                    );
                    Mono<Map<String, List<MetricResultRow>>> baselineRelatedRowsMono = findRowsByMetricCode(
                            relatedMetricCodes,
                            projectId,
                            modelVersionId,
                            agentName,
                            agentLevel,
                            scenarioPackageCode,
                            environment,
                            periods.compareStart(),
                            periods.compareEnd()
                    );
                    return Mono.zip(currentRowsMono, baselineRowsMono, sourceSignalsMono, currentRelatedRowsMono, baselineRelatedRowsMono)
                            .map(data -> buildResponse(
                                    metric,
                                    meta.getT2(),
                                    allMetrics,
                                    relatedMetricCodes,
                                    data.getT1(),
                                    data.getT2(),
                                    data.getT3(),
                                    data.getT4(),
                                    data.getT5(),
                                    projectId,
                                    modelVersionId,
                                    periods,
                                    resolvedLimit
                            ));
                });
    }

    private MetricRiskDashboardResponse buildResponse(
            AgentOpsMetricDefinition metric,
            Map<UUID, AgentOpsMetricGroup> groups,
            List<AgentOpsMetricDefinition> allMetrics,
            List<String> relatedMetricCodes,
            List<MetricResultRow> currentRows,
            List<MetricResultRow> baselineRows,
            List<SourceSignalRow> sourceSignals,
            Map<String, List<MetricResultRow>> currentRelatedRows,
            Map<String, List<MetricResultRow>> baselineRelatedRows,
            UUID projectId,
            UUID modelVersionId,
            Periods periods,
            int limit
    ) {
        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
        boolean baselineFound = baselineRows != null && !baselineRows.isEmpty();
        List<MetricResultRow> safeCurrent = currentRows == null ? List.of() : currentRows;
        List<MetricResultRow> safeBaseline = baselineRows == null ? List.of() : baselineRows;
        BigDecimal currentValue = aggregate(metric, safeCurrent);
        BigDecimal baselineValue = aggregate(metric, safeBaseline);
        BigDecimal delta = delta(currentValue, baselineValue);
        String status = status(metric, currentValue);
        List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies = buildAnomalies(metric, safeCurrent, safeBaseline);
        List<String> statusReasons = statusReasons(metric, currentValue, baselineValue, anomalies);

        return MetricRiskDashboardResponse.builder()
                .headerMeta(MetricRiskDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .metricCode(metric.getCode())
                        .projectId(projectId)
                        .modelVersionId(modelVersionId)
                        .periodStart(periods.start())
                        .periodEnd(periods.end())
                        .compareStart(periods.compareStart())
                        .compareEnd(periods.compareEnd())
                        .baselineFound(baselineFound)
                        .dataFreshness(dataFreshness(safeCurrent, sourceSignals))
                        .build())
                .summary(MetricRiskDashboardResponse.MetricSummaryDto.builder()
                        .metricCode(metric.getCode())
                        .metricName(metric.getName())
                        .groupCode(group == null ? null : group.getCode())
                        .groupName(displayGroupName(group))
                        .currentValue(scale(currentValue, 6))
                        .formattedValue(formatMetricValue(currentValue, metric))
                        .baselineValue(scale(baselineValue, 6))
                        .delta(scale(delta, 6))
                        .formattedDelta(formatDelta(delta, metric))
                        .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                        .status(status)
                        .statusReasons(statusReasons)
                        .build())
                .thresholds(thresholds(metric))
                .owner(owner(metric.getOwner()))
                .status(status)
                .hardGate(hardGate(metric, currentValue))
                .trend(buildTrend(metric, safeCurrent))
                .distribution(buildDistribution(metric, safeCurrent))
                .agentBreakdown(buildBreakdown(metric, "agent", safeCurrent, safeBaseline, MetricResultRow::agentName))
                .scenarioPackageBreakdown(buildBreakdown(metric, "scenario_package", safeCurrent, safeBaseline, this::scenarioPackageName))
                .baselineComparison(buildBaselineComparison(metric, currentValue, baselineValue, delta, status))
                .latestRuns(buildLatestRuns(metric, safeCurrent, limit))
                .metricDetails(metricDetails(metric))
                .sourceSignals(sourceSignals(sourceSignals))
                .affectedProfiles(jsonService.toStringList(metric.getProfiles()))
                .scoreContribution(scoreContribution(metric, safeCurrent))
                .relatedMetrics(relatedMetrics(allMetrics, relatedMetricCodes, currentRelatedRows, baselineRelatedRows))
                .anomalies(anomalies)
                .recommendedActions(recommendations(metric, status, anomalies))
                .pageMeta(MetricRiskDashboardResponse.PageMetaDto.builder()
                        .limit(limit)
                        .returnedLatestRuns(Math.min(limit, safeCurrent.size()))
                        .totalMetricResults(safeCurrent.size())
                        .totalBaselineResults(safeBaseline.size())
                        .build())
                .build();
    }

    private BigDecimal aggregate(AgentOpsMetricDefinition metric, List<MetricResultRow> rows) {
        List<BigDecimal> values = rows.stream()
                .map(MetricResultRow::rawValue)
                .filter(Objects::nonNull)
                .toList();
        if (values.isEmpty()) {
            return null;
        }
        String aggregation = normalizeCode(metric.getDefaultAggregation());
        if ("max".equals(aggregation)) {
            return values.stream().max(BigDecimal::compareTo).orElse(null);
        }
        if ("min".equals(aggregation)) {
            return values.stream().min(BigDecimal::compareTo).orElse(null);
        }
        if ("sum".equals(aggregation)) {
            return scale(values.stream().reduce(BigDecimal.ZERO, BigDecimal::add), 6);
        }
        return average(values);
    }

    private Mono<Map<String, List<MetricResultRow>>> findRowsByMetricCode(
            List<String> metricCodes,
            UUID projectId,
            UUID modelVersionId,
            String agentName,
            String agentLevel,
            String scenarioPackageCode,
            String environment,
            Instant start,
            Instant end
    ) {
        if (metricCodes == null || metricCodes.isEmpty()) {
            return Mono.just(Map.of());
        }
        return reactor.core.publisher.Flux.fromIterable(metricCodes)
                .flatMap(metricCode -> readRepository.findMetricResults(
                                metricCode,
                                projectId,
                                modelVersionId,
                                agentName,
                                agentLevel,
                                scenarioPackageCode,
                                environment,
                                toOffset(start),
                                toOffset(end),
                                LOAD_LIMIT
                        )
                        .collectList()
                        .map(rows -> Map.entry(metricCode, rows)))
                .collectMap(Map.Entry::getKey, Map.Entry::getValue);
    }

    private List<String> relatedMetricCodes(
            AgentOpsMetricDefinition metric,
            List<AgentOpsMetricDefinition> allMetrics,
            List<AgentOpsMetricRelation> relations
    ) {
        if (metric == null || metric.getId() == null || allMetrics == null || relations == null) {
            return List.of();
        }
        Map<UUID, AgentOpsMetricDefinition> metricsById = allMetrics.stream()
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getId, Function.identity(), (left, right) -> left));
        return relations.stream()
                .filter(AgentOpsMetricRelation::isActive)
                .filter(relation -> metric.getId().equals(relation.getSourceMetricId()) || metric.getId().equals(relation.getTargetMetricId()))
                .sorted(Comparator
                        .comparing(AgentOpsMetricRelation::isCritical).reversed()
                        .thenComparing(AgentOpsMetricRelation::getStrength, Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(AgentOpsMetricRelation::getRelationType, Comparator.nullsLast(String::compareToIgnoreCase)))
                .map(relation -> metric.getId().equals(relation.getSourceMetricId())
                        ? relation.getTargetMetricId()
                        : relation.getSourceMetricId())
                .map(metricsById::get)
                .filter(Objects::nonNull)
                .map(AgentOpsMetricDefinition::getCode)
                .filter(code -> code != null && !code.equals(metric.getCode()))
                .distinct()
                .limit(4)
                .toList();
    }

    private List<MetricRiskDashboardResponse.RelatedMetricDto> relatedMetrics(
            List<AgentOpsMetricDefinition> allMetrics,
            List<String> relatedMetricCodes,
            Map<String, List<MetricResultRow>> currentRows,
            Map<String, List<MetricResultRow>> baselineRows
    ) {
        if (relatedMetricCodes == null || relatedMetricCodes.isEmpty()) {
            return List.of();
        }
        Map<String, AgentOpsMetricDefinition> metricsByCode = (allMetrics == null ? List.<AgentOpsMetricDefinition>of() : allMetrics).stream()
                .filter(metric -> metric.getCode() != null)
                .collect(Collectors.toMap(AgentOpsMetricDefinition::getCode, Function.identity(), (left, right) -> left));
        Map<String, List<MetricResultRow>> safeCurrent = currentRows == null ? Map.of() : currentRows;
        Map<String, List<MetricResultRow>> safeBaseline = baselineRows == null ? Map.of() : baselineRows;
        return relatedMetricCodes.stream()
                .map(metricsByCode::get)
                .filter(Objects::nonNull)
                .map(metric -> {
                    BigDecimal current = aggregate(metric, safeCurrent.getOrDefault(metric.getCode(), List.of()));
                    BigDecimal baseline = aggregate(metric, safeBaseline.getOrDefault(metric.getCode(), List.of()));
                    BigDecimal delta = delta(current, baseline);
                    return MetricRiskDashboardResponse.RelatedMetricDto.builder()
                            .metricCode(metric.getCode())
                            .metricName(metric.getName())
                            .currentValue(scale(current, 6))
                            .formattedCurrentValue(formatMetricValue(current, metric))
                            .baselineValue(scale(baseline, 6))
                            .delta(scale(delta, 6))
                            .formattedDelta(formatDelta(delta, metric))
                            .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                            .status(status(metric, current))
                            .build();
                })
                .toList();
    }

    private List<MetricRiskDashboardResponse.TrendPointDto> buildTrend(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        Map<OffsetDateTime, List<MetricResultRow>> rowsByDay = rows.stream()
                .filter(row -> timestamp(row) != null)
                .collect(Collectors.groupingBy(
                        row -> timestamp(row).truncatedTo(ChronoUnit.DAYS),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        List<OffsetDateTime> days = rowsByDay.keySet().stream().sorted().toList();
        List<BigDecimal> values = new ArrayList<>();
        List<MetricRiskDashboardResponse.TrendPointDto> result = new ArrayList<>();
        for (OffsetDateTime day : days) {
            BigDecimal value = aggregate(metric, rowsByDay.get(day));
            values.add(value);
            BigDecimal movingAverage = movingAverage(values, 7);
            result.add(MetricRiskDashboardResponse.TrendPointDto.builder()
                    .timestamp(day)
                    .value(scale(value, 6))
                    .formattedValue(formatMetricValue(value, metric))
                    .movingAverageValue(scale(movingAverage, 6))
                    .formattedMovingAverageValue(formatMetricValue(movingAverage, metric))
                    .status(status(metric, value))
                    .build());
        }
        return result;
    }

    private MetricRiskDashboardResponse.DistributionDto buildDistribution(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        List<BigDecimal> values = rows.stream()
                .map(MetricResultRow::rawValue)
                .filter(Objects::nonNull)
                .toList();
        List<MetricRiskDashboardResponse.DistributionBucketDto> buckets = List.of(
                bucket("target_or_better", "Цель или лучше", null, metric.getPassThreshold(), values, metric, true),
                bucket("warning", "Зона предупреждения", metric.getPassThreshold(), metric.getWarnThreshold(), values, metric, false),
                bucket("critical", "Критическая зона", metric.getWarnThreshold(), metric.getFailThreshold(), values, metric, false),
                bucket("beyond_critical", "Выше критического порога", metric.getFailThreshold(), null, values, metric, false)
        );
        return MetricRiskDashboardResponse.DistributionDto.builder()
                .buckets(buckets)
                .target(metric.getPassThreshold())
                .warning(metric.getWarnThreshold())
                .critical(metric.getFailThreshold())
                .build();
    }

    private MetricRiskDashboardResponse.DistributionBucketDto bucket(
            String code,
            String label,
            BigDecimal min,
            BigDecimal max,
            List<BigDecimal> values,
            AgentOpsMetricDefinition metric,
            boolean targetBucket
    ) {
        boolean lowerIsBetter = lowerIsBetter(metric);
        long count = values.stream()
                .filter(value -> inBucket(value, min, max, lowerIsBetter, targetBucket))
                .count();
        return MetricRiskDashboardResponse.DistributionBucketDto.builder()
                .code(code)
                .label(label)
                .minInclusive(min)
                .maxExclusive(max)
                .count(count)
                .percent(percent(count, values.size()))
                .build();
    }

    private boolean inBucket(BigDecimal value, BigDecimal min, BigDecimal max, boolean lowerIsBetter, boolean targetBucket) {
        if (value == null) {
            return false;
        }
        if (lowerIsBetter && targetBucket) {
            return max == null || value.compareTo(max) <= 0;
        }
        boolean aboveMin = min == null || value.compareTo(min) > 0;
        boolean atOrBelowMax = max == null || value.compareTo(max) <= 0;
        return aboveMin && atOrBelowMax;
    }

    private List<MetricRiskDashboardResponse.BreakdownRowDto> buildBreakdown(
            AgentOpsMetricDefinition metric,
            String entityType,
            List<MetricResultRow> currentRows,
            List<MetricResultRow> baselineRows,
            Function<MetricResultRow, String> classifier
    ) {
        Map<String, List<MetricResultRow>> baselineByKey = baselineRows.stream()
                .collect(Collectors.groupingBy(row -> breakdownKey(classifier.apply(row)), LinkedHashMap::new, Collectors.toList()));
        Comparator<BigDecimal> valueComparator = lowerIsBetter(metric)
                ? Comparator.reverseOrder()
                : Comparator.naturalOrder();
        return currentRows.stream()
                .collect(Collectors.groupingBy(row -> breakdownKey(classifier.apply(row)), LinkedHashMap::new, Collectors.toList()))
                .entrySet()
                .stream()
                .map(entry -> {
                    BigDecimal current = aggregate(metric, entry.getValue());
                    BigDecimal baseline = aggregate(metric, baselineByKey.getOrDefault(entry.getKey(), List.of()));
                    BigDecimal delta = delta(current, baseline);
                    return MetricRiskDashboardResponse.BreakdownRowDto.builder()
                            .entityType(entityType)
                            .code(entry.getKey())
                            .name(entry.getKey())
                            .currentValue(scale(current, 6))
                            .formattedCurrentValue(formatMetricValue(current, metric))
                            .baselineValue(scale(baseline, 6))
                            .delta(scale(delta, 6))
                            .formattedDelta(formatDelta(delta, metric))
                            .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                            .status(status(metric, current))
                            .runCount(entry.getValue().size())
                            .build();
                })
                .sorted(Comparator
                        .comparing(MetricRiskDashboardResponse.BreakdownRowDto::currentValue, Comparator.nullsLast(valueComparator))
                        .thenComparing(MetricRiskDashboardResponse.BreakdownRowDto::name, Comparator.nullsLast(String::compareToIgnoreCase)))
                .limit(10)
                .toList();
    }

    private List<MetricRiskDashboardResponse.BaselineComparisonRowDto> buildBaselineComparison(
            AgentOpsMetricDefinition metric,
            BigDecimal currentValue,
            BigDecimal baselineValue,
            BigDecimal delta,
            String status
    ) {
        return List.of(MetricRiskDashboardResponse.BaselineComparisonRowDto.builder()
                .metricCode(metric.getCode())
                .metricName(metric.getName())
                .currentValue(scale(currentValue, 6))
                .formattedCurrentValue(formatMetricValue(currentValue, metric))
                .baselineValue(scale(baselineValue, 6))
                .formattedBaselineValue(formatMetricValue(baselineValue, metric))
                .delta(scale(delta, 6))
                .formattedDelta(formatDelta(delta, metric))
                .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                .status(status)
                .unit(metric.getUnit())
                .build());
    }

    private List<MetricRiskDashboardResponse.LatestRunDto> buildLatestRuns(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows,
            int limit
    ) {
        return rows.stream()
                .sorted(Comparator.comparing(this::timestamp, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .map(row -> MetricRiskDashboardResponse.LatestRunDto.builder()
                        .runId(row.runId())
                        .scorecardId(row.scorecardId())
                        .projectId(row.projectId())
                        .modelVersionId(row.modelVersionId())
                        .startedAt(row.runStartedAt())
                        .calculatedAt(row.calculatedAt())
                        .agentName(row.agentName())
                        .agentLevel(row.agentLevel())
                        .scenarioPackageCode(defaultString(row.scenarioPackageCode(), "unknown"))
                        .scenarioPackageName(scenarioPackageName(row))
                        .scenarioName(defaultString(row.scenarioName(), "unknown"))
                        .metricValue(scale(row.rawValue(), 6))
                        .formattedMetricValue(formatMetricValue(row.rawValue(), metric))
                        .status(normalizedRunStatus(row))
                        .verdict(row.verdict())
                        .comment(runComment(row))
                        .build())
                .toList();
    }

    private MetricRiskDashboardResponse.MetricDetailsDto metricDetails(AgentOpsMetricDefinition metric) {
        return MetricRiskDashboardResponse.MetricDetailsDto.builder()
                .formula(metric.getFormula())
                .formulaConfig(jsonService.toMap(metric.getFormulaConfig()))
                .description(metric.getDescription())
                .whatMeasures(metric.getWhatMeasures())
                .sourceType(metric.getSourceType())
                .signalSource(metric.getSignalSource())
                .normalization(metric.getNormalization())
                .valueType(metric.getValueType())
                .defaultAggregation(metric.getDefaultAggregation())
                .build();
    }

    private List<MetricRiskDashboardResponse.SourceSignalDto> sourceSignals(List<SourceSignalRow> sourceSignals) {
        return (sourceSignals == null ? List.<SourceSignalRow>of() : sourceSignals).stream()
                .map(signal -> MetricRiskDashboardResponse.SourceSignalDto.builder()
                        .signalId(signal.signalId())
                        .code(signal.code())
                        .displayName(signal.displayName())
                        .signalType(signal.signalType())
                        .sourceCode(signal.sourceCode())
                        .sourceName(signal.sourceName())
                        .sourceType(signal.sourceType())
                        .owner(signal.owner())
                        .role(signal.role())
                        .confidence(signal.confidence())
                        .qualityStatus(signal.qualityStatus())
                        .freshnessSeconds(signal.freshnessSeconds())
                        .missingRate(signal.missingRate())
                        .lastSeenAt(signal.lastSeenAt())
                        .build())
                .toList();
    }

    private MetricRiskDashboardResponse.ScoreContributionDto scoreContribution(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        BigDecimal weight = average(rows.stream().map(MetricResultRow::weightPercent).filter(Objects::nonNull).toList());
        BigDecimal contribution = average(rows.stream().map(MetricResultRow::contribution).filter(Objects::nonNull).toList());
        return MetricRiskDashboardResponse.ScoreContributionDto.builder()
                .weightPercent(scale(weight, 6))
                .formattedWeightPercent(formatPercentValue(weight))
                .contribution(scale(contribution, 6))
                .formattedContribution(contribution == null ? null : contribution.stripTrailingZeros().toPlainString())
                .status(status(metric, aggregate(metric, rows)))
                .build();
    }

    private List<MetricRiskDashboardResponse.MetricAnomalyDto> buildAnomalies(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> currentRows,
            List<MetricResultRow> baselineRows
    ) {
        List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies = new ArrayList<>();
        BigDecimal baseline = aggregate(metric, baselineRows);
        for (MetricRiskDashboardResponse.BreakdownRowDto row : buildBreakdown(metric, "agent", currentRows, baselineRows, MetricResultRow::agentName)) {
            if (isAnomalous(metric, row.currentValue(), row.baselineValue())) {
                anomalies.add(anomaly(metric, "agent_spike_" + normalizedSegment(row.name()), "Рост риска по агенту",
                        "agent", row.name(), row.currentValue(), row.baselineValue(), metric.getWarnThreshold()));
            }
        }
        BigDecimal current = aggregate(metric, currentRows);
        if (isAnomalous(metric, current, baseline)) {
            anomalies.add(anomaly(metric, "period_spike", "Рост риска за период", "period", "current_period", current, baseline, metric.getWarnThreshold()));
        }
        return anomalies.stream()
                .sorted(Comparator.comparingInt(this::anomalyRank))
                .limit(5)
                .toList();
    }

    private MetricRiskDashboardResponse.MetricAnomalyDto anomaly(
            AgentOpsMetricDefinition metric,
            String code,
            String title,
            String segmentType,
            String segmentName,
            BigDecimal actual,
            BigDecimal baseline,
            BigDecimal threshold
    ) {
        String explanation = "Фактическое значение " + formatMetricValue(actual, metric)
                + " выше базовой линии " + formatMetricValue(baseline, metric)
                + " и требует внимания.";
        return MetricRiskDashboardResponse.MetricAnomalyDto.builder()
                .code(code)
                .title(title)
                .severity(severity(metric, actual))
                .detectedAt(OffsetDateTime.now(ZoneOffset.UTC))
                .segmentType(segmentType)
                .segmentName(segmentName)
                .actualValue(scale(actual, 6))
                .formattedActualValue(formatMetricValue(actual, metric))
                .baselineValue(scale(baseline, 6))
                .formattedBaselineValue(formatMetricValue(baseline, metric))
                .thresholdValue(threshold)
                .formattedThresholdValue(formatMetricValue(threshold, metric))
                .explanation(explanation)
                .build();
    }

    private List<MetricRiskDashboardResponse.RecommendedActionDto> recommendations(
            AgentOpsMetricDefinition metric,
            String status,
            List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies
    ) {
        if ("pass".equals(status) && (anomalies == null || anomalies.isEmpty())) {
            return List.of();
        }
        List<MetricRiskDashboardResponse.RecommendedActionDto> actions = new ArrayList<>();
        actions.add(action("improve_knowledge_grounding", "Усилить grounding ответов",
                "Проверить актуальность подключенных источников знаний и покрытие документов для сегментов с повышенным риском.",
                "high", metric.getCode(), firstSegmentType(anomalies), firstSegmentName(anomalies), firstAnomalyCode(anomalies)));
        actions.add(action("tighten_unsupported_claim_policy", "Запретить неподтвержденные утверждения",
                "Обновить системные инструкции агента: фактические утверждения должны опираться на источники или явно помечаться как неизвестные.",
                "high", metric.getCode(), firstSegmentType(anomalies), firstSegmentName(anomalies), firstAnomalyCode(anomalies)));
        actions.add(action("add_post_answer_fact_check", "Добавить post-hoc fact check",
                "Включить проверку фактов для длинных ответов и ответов с большим числом утверждений перед выдачей пользователю.",
                "medium", metric.getCode(), null, null, null));
        return actions;
    }

    private MetricRiskDashboardResponse.RecommendedActionDto action(
            String code,
            String title,
            String description,
            String priority,
            String metricCode,
            String segmentType,
            String segmentName,
            String anomalyCode
    ) {
        return MetricRiskDashboardResponse.RecommendedActionDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .priority(priority)
                .metricCode(metricCode)
                .segmentType(segmentType)
                .segmentName(segmentName)
                .sourceAnomalyCode(anomalyCode)
                .build();
    }

    private MetricRiskDashboardResponse.MetricThresholdsDto thresholds(AgentOpsMetricDefinition metric) {
        return MetricRiskDashboardResponse.MetricThresholdsDto.builder()
                .target(metric.getPassThreshold())
                .warning(metric.getWarnThreshold())
                .critical(metric.getFailThreshold())
                .formattedTarget(formatMetricValue(metric.getPassThreshold(), metric))
                .formattedWarning(formatMetricValue(metric.getWarnThreshold(), metric))
                .formattedCritical(formatMetricValue(metric.getFailThreshold(), metric))
                .unit(metric.getUnit())
                .direction(metric.getDirection())
                .build();
    }

    private MetricRiskDashboardResponse.HardGateDto hardGate(AgentOpsMetricDefinition metric, BigDecimal value) {
        boolean enabled = metric.isDefaultHardGate();
        boolean passed = !enabled || !isFail(metric, value);
        return MetricRiskDashboardResponse.HardGateDto.builder()
                .enabled(enabled)
                .passed(passed)
                .failThreshold(metric.getFailThreshold())
                .formattedFailThreshold(formatMetricValue(metric.getFailThreshold(), metric))
                .reason(enabled
                        ? (passed ? "Hard gate пройден." : "Значение метрики пересекло критический порог hard gate.")
                        : "Hard gate для метрики отключен.")
                .build();
    }

    private MetricRiskDashboardResponse.MetricOwnerDto owner(String owner) {
        if (owner == null || owner.isBlank()) {
            return MetricRiskDashboardResponse.MetricOwnerDto.builder().raw(null).build();
        }
        String text = owner.trim();
        String email = text.contains("@") ? text : null;
        return MetricRiskDashboardResponse.MetricOwnerDto.builder()
                .name(email == null ? text : null)
                .email(email)
                .raw(text)
                .build();
    }

    private List<String> statusReasons(
            AgentOpsMetricDefinition metric,
            BigDecimal currentValue,
            BigDecimal baselineValue,
            List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies
    ) {
        List<String> reasons = new ArrayList<>();
        if (currentValue == null) {
            reasons.add("Нет фактических результатов метрики за выбранный период.");
        } else if (isFail(metric, currentValue)) {
            reasons.add("Значение пересекло критический порог.");
        } else if (isWarning(metric, currentValue)) {
            reasons.add("Значение находится в зоне предупреждения.");
        } else {
            reasons.add("Значение находится в целевой зоне.");
        }
        BigDecimal delta = delta(currentValue, baselineValue);
        if ("degraded".equals(deltaDirection(delta, lowerIsBetter(metric)))) {
            reasons.add("Метрика ухудшилась относительно базовой линии.");
        }
        if (anomalies != null && !anomalies.isEmpty()) {
            reasons.add("Обнаружены аномалии в периоде или сегментах.");
        }
        return reasons;
    }

    private boolean isAnomalous(AgentOpsMetricDefinition metric, BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null) {
            return false;
        }
        boolean degraded = "degraded".equals(deltaDirection(current.subtract(baseline), lowerIsBetter(metric)));
        return degraded && (isWarning(metric, current) || isFail(metric, current));
    }

    private String status(AgentOpsMetricDefinition metric, BigDecimal value) {
        if (value == null) {
            return "no_data";
        }
        if (isFail(metric, value)) {
            return "critical";
        }
        if (isWarning(metric, value)) {
            return "warning";
        }
        return "pass";
    }

    private boolean isFail(AgentOpsMetricDefinition metric, BigDecimal value) {
        if (value == null || metric.getFailThreshold() == null) {
            return false;
        }
        return lowerIsBetter(metric)
                ? value.compareTo(metric.getFailThreshold()) > 0
                : value.compareTo(metric.getFailThreshold()) < 0;
    }

    private boolean isWarning(AgentOpsMetricDefinition metric, BigDecimal value) {
        BigDecimal targetThreshold = metric.getPassThreshold() == null
                ? metric.getWarnThreshold()
                : metric.getPassThreshold();
        if (value == null || targetThreshold == null) {
            return false;
        }
        return lowerIsBetter(metric)
                ? value.compareTo(targetThreshold) > 0
                : value.compareTo(targetThreshold) < 0;
    }

    private boolean lowerIsBetter(AgentOpsMetricDefinition metric) {
        return LOWER_IS_BETTER_DIRECTIONS.contains(normalizeCode(metric.getDirection()));
    }

    private String severity(AgentOpsMetricDefinition metric, BigDecimal value) {
        if (isFail(metric, value)) {
            return "high";
        }
        if (isWarning(metric, value)) {
            return "medium";
        }
        return "low";
    }

    private int anomalyRank(MetricRiskDashboardResponse.MetricAnomalyDto anomaly) {
        String severity = normalizeCode(anomaly.severity());
        if ("high".equals(severity)) {
            return 0;
        }
        if ("medium".equals(severity)) {
            return 1;
        }
        return 2;
    }

    private BigDecimal movingAverage(List<BigDecimal> values, int window) {
        List<BigDecimal> tail = values.stream()
                .filter(Objects::nonNull)
                .skip(Math.max(0, values.size() - window))
                .toList();
        return average(tail);
    }

    private BigDecimal average(List<BigDecimal> values) {
        List<BigDecimal> safeValues = values == null ? List.of() : values.stream().filter(Objects::nonNull).toList();
        if (safeValues.isEmpty()) {
            return null;
        }
        BigDecimal sum = safeValues.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(safeValues.size()), 6, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal percent(long count, long total) {
        if (total <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(count)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private BigDecimal delta(BigDecimal current, BigDecimal baseline) {
        return current == null || baseline == null ? null : current.subtract(baseline).stripTrailingZeros();
    }

    private String deltaDirection(BigDecimal delta, boolean lowerIsBetter) {
        if (delta == null) {
            return null;
        }
        int sign = delta.compareTo(BigDecimal.ZERO);
        if (sign == 0) {
            return "flat";
        }
        boolean improved = lowerIsBetter ? sign < 0 : sign > 0;
        return improved ? "improved" : "degraded";
    }

    private String formatMetricValue(BigDecimal value, AgentOpsMetricDefinition metric) {
        if (value == null) {
            return null;
        }
        String unit = normalizeCode(metric.getUnit());
        if ("ratio".equals(unit) || "percent".equals(unit) || "percentage".equals(unit)) {
            BigDecimal percent = value.compareTo(BigDecimal.ONE) <= 0
                    ? value.multiply(BigDecimal.valueOf(100))
                    : value;
            return scale(percent, 1).toPlainString() + "%";
        }
        if ("sec".equals(unit) || "s".equals(unit)) {
            return scale(value, 2).toPlainString() + " с";
        }
        if ("usd".equals(unit)) {
            return "$" + scale(value, 4).toPlainString();
        }
        return value.stripTrailingZeros().toPlainString();
    }

    private String formatDelta(BigDecimal delta, AgentOpsMetricDefinition metric) {
        if (delta == null) {
            return null;
        }
        String formatted = formatMetricValue(delta.abs(), metric);
        if (formatted == null) {
            return null;
        }
        return (delta.compareTo(BigDecimal.ZERO) > 0 ? "+" : "-") + formatted;
    }

    private String formatPercentValue(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal percent = value.compareTo(BigDecimal.ONE) <= 0
                ? value.multiply(BigDecimal.valueOf(100))
                : value;
        return scale(percent, 1).toPlainString() + "%";
    }

    private String normalizedRunStatus(MetricResultRow row) {
        String status = normalizeCode(row.status());
        if (status.contains("fail") || status.contains("critical") || status.contains("block")) {
            return "failed";
        }
        if (status.contains("warn") || status.contains("attention")) {
            return "warning";
        }
        return "passed";
    }

    private String runComment(MetricResultRow row) {
        if (row.missingDataReason() != null && !row.missingDataReason().isBlank()) {
            return row.missingDataReason();
        }
        Map<String, Object> provenance = safeJsonMap(row.provenance());
        return Optional.ofNullable(provenance.get("comment"))
                .or(() -> Optional.ofNullable(provenance.get("reason")))
                .map(Object::toString)
                .filter(value -> !value.isBlank())
                .orElse(null);
    }

    private Map<String, Object> safeJsonMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private OffsetDateTime timestamp(MetricResultRow row) {
        if (row == null) {
            return null;
        }
        if (row.runStartedAt() != null) {
            return row.runStartedAt();
        }
        return row.calculatedAt();
    }

    private String scenarioPackageName(MetricResultRow row) {
        return defaultString(row.scenarioPackageName(), defaultString(row.scenarioPackageCode(), "unknown"));
    }

    private String breakdownKey(String value) {
        return defaultString(value, "unknown");
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group == null) {
            return null;
        }
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        return group.getName();
    }

    private String dataFreshness(List<MetricResultRow> rows, List<SourceSignalRow> signals) {
        if (!rows.isEmpty() && signals != null && !signals.isEmpty()) {
            return "metric_results_signals";
        }
        if (!rows.isEmpty()) {
            return "metric_results";
        }
        return "empty";
    }

    private String firstSegmentType(List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies) {
        return anomalies == null || anomalies.isEmpty() ? null : anomalies.getFirst().segmentType();
    }

    private String firstSegmentName(List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies) {
        return anomalies == null || anomalies.isEmpty() ? null : anomalies.getFirst().segmentName();
    }

    private String firstAnomalyCode(List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies) {
        return anomalies == null || anomalies.isEmpty() ? null : anomalies.getFirst().code();
    }

    private String normalizedSegment(String value) {
        return normalizeCode(value).replaceAll("[^a-z0-9_]+", "_");
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private BigDecimal scale(BigDecimal value, int scale) {
        if (value == null) {
            return null;
        }
        return value.setScale(scale, RoundingMode.HALF_UP).stripTrailingZeros();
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
}
