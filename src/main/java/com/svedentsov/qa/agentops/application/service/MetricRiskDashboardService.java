package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.MetricRiskDashboardResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricThresholdProfile;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricThresholdProfileRepository;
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
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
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
    private final AgentOpsMetricThresholdProfileRepository thresholdProfileRepository;
    private final AgentOpsMetricRelationRepository relationRepository;
    private final MetricRiskDashboardReadRepository readRepository;
    private final AgentOpsRecommendationService recommendationService;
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
        return getDashboard(
                metricCode,
                projectId,
                modelVersionId,
                start,
                end,
                compareStart,
                compareEnd,
                agentName,
                agentLevel,
                scenarioPackageCode,
                environment,
                null,
                null,
                limit
        );
    }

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
            String modelName,
            int limit
    ) {
        return getDashboard(
                metricCode,
                projectId,
                modelVersionId,
                start,
                end,
                compareStart,
                compareEnd,
                agentName,
                agentLevel,
                scenarioPackageCode,
                environment,
                modelName,
                null,
                limit
        );
    }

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
            String modelName,
            String granularity,
            int limit
    ) {
        if (metricCode == null || metricCode.isBlank()) {
            return Mono.error(new IllegalArgumentException("Код метрики обязателен"));
        }
        String normalizedMetricCode = normalizeCode(metricCode);
        Periods periods = resolvePeriods(start, end, compareStart, compareEnd);
        Granularity resolvedGranularity = resolveGranularity(granularity, periods);
        int resolvedLimit = Math.max(limit, 1);

        Mono<AgentOpsMetricDefinition> metricMono = metricDefinitionRepository.findByCode(normalizedMetricCode)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Определение метрики не найдено: " + normalizedMetricCode)));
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
                    Mono<List<MetricRiskDashboardResponse.RecommendedActionDto>> actionsMono = recommendationService
                            .getMetricActions(projectId, metric.getId(), null, null, 20)
                            .collectList();
                    Mono<List<AgentOpsMetricThresholdProfile>> thresholdProfilesMono = thresholdProfileRepository
                            .findByMetricId(metric.getId())
                            .collectList();
                    return Mono.zip(currentRowsMono, baselineRowsMono, sourceSignalsMono, currentRelatedRowsMono, baselineRelatedRowsMono, actionsMono, thresholdProfilesMono)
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
                                    data.getT6(),
                                    data.getT7(),
                                    projectId,
                                    modelVersionId,
                                    periods,
                                    environment,
                                    modelName,
                                    resolvedGranularity,
                                    resolvedLimit
                            ));
                });
    }

    public Mono<List<MetricRiskDashboardResponse.LatestRunDto>> getDashboardRuns(
            String metricCode,
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            String agentName,
            String agentLevel,
            String scenarioPackageCode,
            String environment,
            BigDecimal minValue,
            BigDecimal maxValue,
            boolean includeMin,
            boolean includeMax,
            boolean criticalOnly,
            int limit
    ) {
        return getDashboardRuns(
                metricCode,
                projectId,
                modelVersionId,
                start,
                end,
                agentName,
                agentLevel,
                scenarioPackageCode,
                environment,
                null,
                minValue,
                maxValue,
                includeMin,
                includeMax,
                criticalOnly,
                limit
        );
    }

    public Mono<List<MetricRiskDashboardResponse.LatestRunDto>> getDashboardRuns(
            String metricCode,
            UUID projectId,
            UUID modelVersionId,
            Instant start,
            Instant end,
            String agentName,
            String agentLevel,
            String scenarioPackageCode,
            String environment,
            String modelName,
            BigDecimal minValue,
            BigDecimal maxValue,
            boolean includeMin,
            boolean includeMax,
            boolean criticalOnly,
            int limit
    ) {
        if (metricCode == null || metricCode.isBlank()) {
            return Mono.error(new IllegalArgumentException("Код метрики обязателен"));
        }
        String normalizedMetricCode = normalizeCode(metricCode);
        Periods periods = resolvePeriods(start, end, null, null);
        int resolvedLimit = Math.max(limit, 1);
        Mono<AgentOpsMetricDefinition> metricMono = metricDefinitionRepository.findByCode(normalizedMetricCode)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Определение метрики не найдено: " + normalizedMetricCode)));
        Mono<List<MetricResultRow>> rowsMono = readRepository.findMetricResults(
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
        return Mono.zip(metricMono, rowsMono)
                .map(data -> {
                    AgentOpsMetricDefinition metric = data.getT1();
                    List<MetricResultRow> rows = filterRowsByModel(data.getT2(), modelName).stream()
                            .filter(row -> row.rawValue() != null)
                            .filter(row -> !criticalOnly || isFail(metric, row.rawValue()))
                            .filter(row -> minValue == null && maxValue == null
                                    || inRange(row.rawValue(), minValue, maxValue, includeMin, includeMax))
                            .toList();
                    return buildLatestRuns(metric, rows, resolvedLimit);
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
            List<MetricRiskDashboardResponse.RecommendedActionDto> recommendedActions,
            List<AgentOpsMetricThresholdProfile> thresholdProfiles,
            UUID projectId,
            UUID modelVersionId,
            Periods periods,
            String environment,
            String modelName,
            Granularity granularity,
            int limit
    ) {
        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
        AgentOpsMetricThresholdProfile selectedThresholdProfile = selectThresholdProfile(thresholdProfiles, environment);
        applyThresholdProfile(metric, selectedThresholdProfile);
        List<MetricResultRow> currentAttempts = filterRowsByModel(currentRows == null ? List.of() : currentRows, modelName);
        List<MetricResultRow> baselineAttempts = filterRowsByModel(baselineRows == null ? List.of() : baselineRows, modelName);
        List<MetricResultRow> safeCurrent = measuredRows(currentAttempts);
        List<MetricResultRow> safeBaseline = measuredRows(baselineAttempts);
        Map<String, List<MetricResultRow>> filteredCurrentRelatedRows = filterRowsByModel(currentRelatedRows, modelName);
        Map<String, List<MetricResultRow>> filteredBaselineRelatedRows = filterRowsByModel(baselineRelatedRows, modelName);
        boolean baselineFound = !safeBaseline.isEmpty();
        BigDecimal currentValue = aggregate(metric, safeCurrent);
        BigDecimal baselineValue = aggregate(metric, safeBaseline);
        BigDecimal delta = delta(currentValue, baselineValue);
        BigDecimal deltaPercent = deltaPercent(currentValue, baselineValue);
        String status = status(metric, currentValue);
        MetricRiskDashboardResponse.DistributionDto distribution = buildDistribution(metric, safeCurrent);
        List<MetricRiskDashboardResponse.BreakdownRowDto> agentBreakdown = buildBreakdown(
                metric,
                "agent",
                safeCurrent,
                safeBaseline,
                MetricResultRow::agentName,
                MetricResultRow::agentName
        );
        List<MetricRiskDashboardResponse.BreakdownRowDto> modelBreakdown = buildBreakdown(
                metric,
                "model",
                safeCurrent,
                safeBaseline,
                this::modelName,
                this::modelName
        );
        List<MetricRiskDashboardResponse.BreakdownRowDto> scenarioPackageBreakdown = buildBreakdown(
                metric,
                "scenario_package",
                safeCurrent,
                safeBaseline,
                MetricResultRow::scenarioPackageCode,
                this::scenarioPackageName
        );
        List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies = buildAnomalies(
                metric,
                safeCurrent,
                safeBaseline,
                distribution,
                agentBreakdown,
                modelBreakdown,
                scenarioPackageBreakdown
        );
        List<String> statusReasons = statusReasons(metric, currentValue, baselineValue, anomalies);
        List<MetricRiskDashboardResponse.SourceSignalDto> sourceSignalDtos = sourceSignals(sourceSignals);
        List<MetricRiskDashboardResponse.RelatedMetricDto> relatedMetricDtos = relatedMetrics(
                allMetrics,
                relatedMetricCodes,
                filteredCurrentRelatedRows,
                filteredBaselineRelatedRows
        );
        MetricRiskDashboardResponse.TokenCorrelationDto tokenCorrelation = buildTokenCorrelation(metric, safeCurrent);
        List<MetricRiskDashboardResponse.RecommendedActionDto> actionDtos = recommendedActions(recommendedActions);
        MetricRiskDashboardResponse.DataQualityDto dataQuality = dataQuality(currentAttempts, baselineAttempts, sourceSignals);
        MetricRiskDashboardResponse.AnalysisPanelDto analysisPanel = buildAnalysisPanel(
                metric,
                anomalies,
                agentBreakdown,
                modelBreakdown,
                tokenCorrelation,
                actionDtos,
                relatedMetricDtos
        );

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
                        .granularity(granularity.code())
                        .build())
                .summary(MetricRiskDashboardResponse.MetricSummaryDto.builder()
                        .metricCode(metric.getCode())
                        .metricName(displayMetricName(metric))
                        .groupCode(group == null ? null : group.getCode())
                        .groupName(displayGroupName(group))
                        .currentValue(scale(currentValue, 6))
                        .formattedValue(formatMetricValue(currentValue, metric))
                        .baselineValue(scale(baselineValue, 6))
                        .delta(scale(delta, 6))
                        .formattedDelta(formatDelta(delta, metric))
                        .deltaPercent(scale(deltaPercent, 2))
                        .formattedDeltaPercent(formatSignedPercent(deltaPercent))
                        .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                        .status(status)
                        .statusReasons(statusReasons)
                        .build())
                .thresholds(thresholds(metric))
                .thresholdProfile(thresholdProfile(metric, selectedThresholdProfile))
                .owner(owner(metric.getOwner()))
                .status(status)
                .hardGate(hardGate(metric, currentValue))
                .trend(buildTrend(metric, safeCurrent, granularity))
                .distribution(distribution)
                .agentBreakdown(agentBreakdown)
                .modelBreakdown(modelBreakdown)
                .scenarioPackageBreakdown(scenarioPackageBreakdown)
                .baselineComparison(buildBaselineComparison(metric, currentValue, baselineValue, delta, status, relatedMetricDtos))
                .latestRuns(buildLatestRuns(metric, currentAttempts, limit))
                .versionComparison(buildVersionComparison(metric, safeCurrent, safeBaseline))
                .metricDetails(metricDetails(metric))
                .sourceSignals(sourceSignalDtos)
                .dataQuality(dataQuality)
                .affectedProfiles(jsonService.toStringList(metric.getProfiles()))
                .scoreContribution(scoreContribution(metric, safeCurrent))
                .relatedMetrics(relatedMetricDtos)
                .anomalies(anomalies)
                .tokenCorrelation(tokenCorrelation)
                .analysisPanel(analysisPanel)
                .recommendedActions(actionDtos)
                .pageMeta(MetricRiskDashboardResponse.PageMetaDto.builder()
                        .limit(limit)
                        .returnedLatestRuns(Math.min(limit, currentAttempts.size()))
                        .totalMetricResults(safeCurrent.size())
                        .totalBaselineResults(safeBaseline.size())
                        .totalMetricAttempts(currentAttempts.size())
                        .totalBaselineAttempts(baselineAttempts.size())
                        .build())
                .build();
    }

    private List<MetricResultRow> measuredRows(List<MetricResultRow> rows) {
        return (rows == null ? List.<MetricResultRow>of() : rows).stream()
                .filter(row -> row.rawValue() != null)
                .toList();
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
        if ("p95".equals(aggregation) || "percentile_95".equals(aggregation) || "percentile95".equals(aggregation)) {
            return percentile(values, 0.95d);
        }
        return average(values);
    }

    private BigDecimal percentile(List<BigDecimal> values, double percentile) {
        List<BigDecimal> safeValues = values == null ? List.<BigDecimal>of() : values.stream()
                .filter(Objects::nonNull)
                .sorted()
                .toList();
        if (safeValues.isEmpty()) {
            return null;
        }
        int index = Math.max(0, (int) Math.ceil(safeValues.size() * percentile) - 1);
        return scale(safeValues.get(index), 6);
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
                            .metricName(displayMetricName(metric))
                            .currentValue(scale(current, 6))
                            .formattedCurrentValue(formatMetricValue(current, metric))
                            .baselineValue(scale(baseline, 6))
                            .delta(scale(delta, 6))
                            .formattedDelta(formatDelta(delta, metric))
                            .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                            .status(status(metric, current))
                            .formattedBaselineValue(formatMetricValue(baseline, metric))
                            .build();
                })
                .toList();
    }

    private List<MetricRiskDashboardResponse.TrendPointDto> buildTrend(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows,
            Granularity granularity
    ) {
        Map<OffsetDateTime, List<MetricResultRow>> rowsByBucket = rows.stream()
                .filter(row -> timestamp(row) != null)
                .sorted(Comparator.comparing(this::timestamp))
                .collect(Collectors.groupingBy(
                        row -> bucketStart(timestamp(row), granularity),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        List<OffsetDateTime> buckets = rowsByBucket.keySet().stream().sorted().toList();
        List<BigDecimal> values = new ArrayList<>();
        List<MetricRiskDashboardResponse.TrendPointDto> result = new ArrayList<>();
        for (OffsetDateTime bucket : buckets) {
            List<MetricResultRow> bucketRows = rowsByBucket.get(bucket);
            BigDecimal value = aggregate(metric, bucketRows);
            values.add(value);
            BigDecimal movingAverage = movingAverage(values, 7);
            result.add(MetricRiskDashboardResponse.TrendPointDto.builder()
                    .timestamp(bucket)
                    .value(scale(value, 6))
                    .formattedValue(formatMetricValue(value, metric))
                    .movingAverageValue(scale(movingAverage, 6))
                    .formattedMovingAverageValue(formatMetricValue(movingAverage, metric))
                    .status(status(metric, value))
                    .sampleCount(bucketRows == null ? 0 : bucketRows.size())
                    .drillDownParams(trendDrillDownParams(metric, bucket, granularity))
                    .build());
        }
        return result;
    }

    private Map<String, String> trendDrillDownParams(
            AgentOpsMetricDefinition metric,
            OffsetDateTime bucket,
            Granularity granularity
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("metricCode", metric.getCode());
        params.put("start", bucket.toInstant().toString());
        params.put("end", bucket.plusMinutes(granularity.minutes()).toInstant().toString());
        params.put("granularity", granularity.code());
        return params;
    }

    private OffsetDateTime bucketStart(OffsetDateTime timestamp, Granularity granularity) {
        OffsetDateTime utc = timestamp.withOffsetSameInstant(ZoneOffset.UTC);
        if ("1w".equals(granularity.code())) {
            return utc.truncatedTo(ChronoUnit.DAYS)
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        }
        if ("1d".equals(granularity.code())) {
            return utc.truncatedTo(ChronoUnit.DAYS);
        }
        if ("1h".equals(granularity.code())) {
            return utc.truncatedTo(ChronoUnit.HOURS);
        }
        int minute = (utc.getMinute() / granularity.minutes()) * granularity.minutes();
        return utc.withMinute(minute).withSecond(0).withNano(0);
    }

    private MetricRiskDashboardResponse.DistributionDto buildDistribution(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        List<MetricResultRow> rowsWithValues = rows.stream()
                .filter(row -> row.rawValue() != null)
                .toList();
        if (rowsWithValues.isEmpty()) {
            return MetricRiskDashboardResponse.DistributionDto.builder()
                    .buckets(List.of())
                    .target(metric.getPassThreshold())
                    .warning(metric.getWarnThreshold())
                    .critical(metric.getFailThreshold())
                    .build();
        }
        List<MetricRiskDashboardResponse.DistributionBucketDto> buckets = isLatencyMetric(metric)
                ? latencyBuckets(metric, rowsWithValues)
                : lowerIsBetter(metric)
                ? lowerIsBetterBuckets(metric, rowsWithValues)
                : higherIsBetterBuckets(metric, rowsWithValues);
        return MetricRiskDashboardResponse.DistributionDto.builder()
                .buckets(buckets)
                .target(metric.getPassThreshold())
                .warning(metric.getWarnThreshold())
                .critical(metric.getFailThreshold())
                .build();
    }

    private List<MetricRiskDashboardResponse.DistributionBucketDto> latencyBuckets(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        List<MetricRiskDashboardResponse.DistributionBucketDto> buckets = new ArrayList<>();
        BigDecimal one = BigDecimal.ONE;
        for (int index = 0; index < 7; index++) {
            BigDecimal min = BigDecimal.valueOf(index);
            BigDecimal max = min.add(one);
            buckets.add(bucket(
                    "latency_" + index + "_" + (index + 1) + "s",
                    index + "-" + (index + 1) + "s",
                    min,
                    max,
                    true,
                    false,
                    rows,
                    metric,
                    bucketStatus(metric, min, max)
            ));
        }
        buckets.add(bucket(
                "latency_7s_plus",
                "7s+",
                BigDecimal.valueOf(7),
                null,
                true,
                false,
                rows,
                metric,
                bucketStatus(metric, BigDecimal.valueOf(7), null)
        ));
        return buckets;
    }

    private String bucketStatus(AgentOpsMetricDefinition metric, BigDecimal min, BigDecimal max) {
        BigDecimal representative = max == null ? min : max;
        if (representative == null) {
            return "pass";
        }
        if (isFail(metric, representative) || (min != null && isFail(metric, min))) {
            return "critical";
        }
        if (isWarning(metric, representative) || (min != null && isWarning(metric, min))) {
            return "warning";
        }
        return "pass";
    }

    private List<MetricRiskDashboardResponse.DistributionBucketDto> lowerIsBetterBuckets(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        return List.of(
                bucket("target_or_better", "0 - цель", null, metric.getPassThreshold(), true, true, rows, metric, "pass"),
                bucket("above_target", "цель - предупреждение", metric.getPassThreshold(), metric.getWarnThreshold(), false, true, rows, metric, "warning"),
                bucket("above_warning", "предупреждение - критично", metric.getWarnThreshold(), metric.getFailThreshold(), false, true, rows, metric, "warning"),
                bucket("above_critical", "Выше критического", metric.getFailThreshold(), null, false, true, rows, metric, "critical")
        );
    }

    private List<MetricRiskDashboardResponse.DistributionBucketDto> higherIsBetterBuckets(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        return List.of(
                bucket("target_or_better", "цель или выше", metric.getPassThreshold(), null, true, true, rows, metric, "pass"),
                bucket("below_target", "предупреждение - цель", metric.getWarnThreshold(), metric.getPassThreshold(), true, false, rows, metric, "warning"),
                bucket("below_warning", "критично - предупреждение", metric.getFailThreshold(), metric.getWarnThreshold(), true, false, rows, metric, "warning"),
                bucket("below_critical", "Ниже критического", null, metric.getFailThreshold(), true, false, rows, metric, "critical")
        );
    }

    private MetricRiskDashboardResponse.DistributionBucketDto bucket(
            String code,
            String label,
            BigDecimal min,
            BigDecimal max,
            boolean includeMin,
            boolean includeMax,
            List<MetricResultRow> rows,
            AgentOpsMetricDefinition metric,
            String status
    ) {
        List<MetricResultRow> matchingRows = rows.stream()
                .filter(row -> inRange(row.rawValue(), min, max, includeMin, includeMax))
                .toList();
        long count = matchingRows.size();
        long criticalRunCount = matchingRows.stream()
                .filter(row -> isFail(metric, row.rawValue()))
                .count();
        return MetricRiskDashboardResponse.DistributionBucketDto.builder()
                .code(code)
                .label(label)
                .minInclusive(min)
                .maxExclusive(max)
                .count(count)
                .percent(percent(count, rows.size()))
                .status(status)
                .criticalRunCount(criticalRunCount)
                .criticalRunPercent(percent(criticalRunCount, rows.size()))
                .drillDownParams(distributionDrillDownParams(metric, code, min, max, includeMin, includeMax, status))
                .build();
    }

    private boolean inRange(BigDecimal value, BigDecimal min, BigDecimal max, boolean includeMin, boolean includeMax) {
        if (value == null) {
            return false;
        }
        boolean aboveMin = min == null || (includeMin ? value.compareTo(min) >= 0 : value.compareTo(min) > 0);
        boolean atOrBelowMax = max == null || (includeMax ? value.compareTo(max) <= 0 : value.compareTo(max) < 0);
        return aboveMin && atOrBelowMax;
    }

    private Map<String, String> distributionDrillDownParams(
            AgentOpsMetricDefinition metric,
            String bucketCode,
            BigDecimal min,
            BigDecimal max,
            boolean includeMin,
            boolean includeMax,
            String status
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("metricCode", metric.getCode());
        params.put("bucketCode", bucketCode);
        params.put("status", status);
        if (min != null) {
            params.put("minValue", min.stripTrailingZeros().toPlainString());
            params.put("includeMin", Boolean.toString(includeMin));
        }
        if (max != null) {
            params.put("maxValue", max.stripTrailingZeros().toPlainString());
            params.put("includeMax", Boolean.toString(includeMax));
        }
        if (isCriticalBucket(bucketCode)) {
            params.put("criticalOnly", "true");
        }
        return params;
    }

    private List<MetricRiskDashboardResponse.BreakdownRowDto> buildBreakdown(
            AgentOpsMetricDefinition metric,
            String entityType,
            List<MetricResultRow> currentRows,
            List<MetricResultRow> baselineRows,
            Function<MetricResultRow, String> keyClassifier,
            Function<MetricResultRow, String> nameClassifier
    ) {
        long totalRuns = currentRows.size();
        long totalTokens = currentRows.stream()
                .map(this::totalTokens)
                .filter(Objects::nonNull)
                .mapToLong(Integer::longValue)
                .sum();
        Map<String, List<MetricResultRow>> baselineByKey = baselineRows.stream()
                .filter(row -> breakdownKey(keyClassifier.apply(row)) != null)
                .collect(Collectors.groupingBy(row -> breakdownKey(keyClassifier.apply(row)), LinkedHashMap::new, Collectors.toList()));
        Comparator<BigDecimal> valueComparator = lowerIsBetter(metric)
                ? Comparator.reverseOrder()
                : Comparator.naturalOrder();
        return currentRows.stream()
                .filter(row -> breakdownKey(keyClassifier.apply(row)) != null)
                .collect(Collectors.groupingBy(row -> breakdownKey(keyClassifier.apply(row)), LinkedHashMap::new, Collectors.toList()))
                .entrySet()
                .stream()
                .map(entry -> {
                    BigDecimal current = aggregate(metric, entry.getValue());
                    BigDecimal baseline = aggregate(metric, baselineByKey.getOrDefault(entry.getKey(), List.of()));
                    BigDecimal delta = delta(current, baseline);
                    BigDecimal deltaPercent = deltaPercent(current, baseline);
                    long rowTokens = entry.getValue().stream()
                            .map(this::totalTokens)
                            .filter(Objects::nonNull)
                            .mapToLong(Integer::longValue)
                            .sum();
                    String name = entry.getValue().stream()
                            .map(nameClassifier)
                            .filter(value -> value != null && !value.isBlank())
                            .findFirst()
                            .orElse(entry.getKey());
                    return MetricRiskDashboardResponse.BreakdownRowDto.builder()
                            .entityType(entityType)
                            .code(entry.getKey())
                            .name(name)
                            .currentValue(scale(current, 6))
                            .formattedCurrentValue(formatMetricValue(current, metric))
                            .baselineValue(scale(baseline, 6))
                            .formattedBaselineValue(formatMetricValue(baseline, metric))
                            .delta(scale(delta, 6))
                            .formattedDelta(formatDelta(delta, metric))
                            .deltaPercent(scale(deltaPercent, 2))
                            .formattedDeltaPercent(formatSignedPercent(deltaPercent))
                            .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                            .status(status(metric, current))
                            .runCount(entry.getValue().size())
                            .runSharePercent(percent(entry.getValue().size(), totalRuns))
                            .formattedRunSharePercent(formatPercentValue(percent(entry.getValue().size(), totalRuns)))
                            .totalTokens(rowTokens)
                            .tokenSharePercent(percent(rowTokens, totalTokens))
                            .formattedTokenSharePercent(formatPercentValue(percent(rowTokens, totalTokens)))
                            .drillDownParams(breakdownDrillDownParams(metric, entityType, entry.getKey(), name))
                            .build();
                })
                .sorted(Comparator
                        .comparing(MetricRiskDashboardResponse.BreakdownRowDto::currentValue, Comparator.nullsLast(valueComparator))
                        .thenComparing(MetricRiskDashboardResponse.BreakdownRowDto::name, Comparator.nullsLast(String::compareToIgnoreCase)))
                .limit(10)
                .toList();
    }

    private Map<String, String> breakdownDrillDownParams(
            AgentOpsMetricDefinition metric,
            String entityType,
            String code,
            String name
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("metricCode", metric.getCode());
        params.put("entityType", entityType);
        if ("agent".equals(entityType)) {
            params.put("agentName", name);
        } else if ("model".equals(entityType)) {
            params.put("modelName", name);
        } else if ("scenario_package".equals(entityType)) {
            params.put("scenarioPackageCode", code);
        } else {
            params.put("segmentCode", code);
        }
        return params;
    }

    private List<MetricRiskDashboardResponse.BaselineComparisonRowDto> buildBaselineComparison(
            AgentOpsMetricDefinition metric,
            BigDecimal currentValue,
            BigDecimal baselineValue,
            BigDecimal delta,
            String status,
            List<MetricRiskDashboardResponse.RelatedMetricDto> relatedMetrics
    ) {
        List<MetricRiskDashboardResponse.BaselineComparisonRowDto> rows = new ArrayList<>();
        rows.add(MetricRiskDashboardResponse.BaselineComparisonRowDto.builder()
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
        List<MetricRiskDashboardResponse.RelatedMetricDto> safeRelatedMetrics =
                relatedMetrics == null ? List.of() : relatedMetrics;
        for (MetricRiskDashboardResponse.RelatedMetricDto relatedMetric : safeRelatedMetrics) {
            rows.add(MetricRiskDashboardResponse.BaselineComparisonRowDto.builder()
                    .metricCode(relatedMetric.metricCode())
                    .metricName(relatedMetric.metricName())
                    .currentValue(relatedMetric.currentValue())
                    .formattedCurrentValue(relatedMetric.formattedCurrentValue())
                    .baselineValue(relatedMetric.baselineValue())
                    .formattedBaselineValue(relatedMetric.formattedBaselineValue())
                    .delta(relatedMetric.delta())
                    .formattedDelta(relatedMetric.formattedDelta())
                    .deltaDirection(relatedMetric.deltaDirection())
                    .status(relatedMetric.status())
                    .build());
        }
        return rows;
    }

    private List<MetricRiskDashboardResponse.LatestRunDto> buildLatestRuns(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows,
        int limit
    ) {
        return rows.stream()
                .sorted(Comparator.comparing(this::calculationTimestamp, Comparator.nullsLast(Comparator.reverseOrder())))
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
                        .modelName(modelName(row))
                        .totalTokens(totalTokens(row))
                        .inputTokens(inputTokens(row))
                        .outputTokens(outputTokens(row))
                        .scenarioPackageCode(defaultString(row.scenarioPackageCode(), null))
                        .scenarioPackageName(scenarioPackageName(row))
                        .scenarioName(defaultString(row.scenarioName(), null))
                        .metricValue(scale(row.rawValue(), 6))
                        .formattedMetricValue(formatMetricValue(row.rawValue(), metric))
                        .status(normalizedRunStatus(row))
                        .verdict(row.verdict())
                        .tags(runTags(row))
                        .comment(runComment(metric, row))
                        .inspectorPath(runInspectorPath(row, metric.getCode(), null))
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
                        .drillDownParams(sourceSignalDrillDownParams(signal))
                        .build())
                .toList();
    }

    private Map<String, String> sourceSignalDrillDownParams(SourceSignalRow signal) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("selectedSignalCode", signal.code());
        if (signal.sourceCode() != null) {
            params.put("sourceCode", signal.sourceCode());
        }
        if (signal.role() != null) {
            params.put("role", signal.role());
        }
        return params;
    }

    private List<MetricRiskDashboardResponse.RecommendedActionDto> recommendedActions(
            List<MetricRiskDashboardResponse.RecommendedActionDto> storedActions
    ) {
        Map<String, MetricRiskDashboardResponse.RecommendedActionDto> unique = new LinkedHashMap<>();
        for (MetricRiskDashboardResponse.RecommendedActionDto action : storedActions == null ? List.<MetricRiskDashboardResponse.RecommendedActionDto>of() : storedActions) {
            unique.put(recommendationKey(action), action);
        }
        return new ArrayList<>(unique.values());
    }

    private Optional<MetricRiskDashboardResponse.BreakdownRowDto> firstProblemBreakdown(
            List<MetricRiskDashboardResponse.BreakdownRowDto> rows
    ) {
        return (rows == null ? List.<MetricRiskDashboardResponse.BreakdownRowDto>of() : rows).stream()
                .filter(row -> row.currentValue() != null)
                .filter(row -> "warning".equals(row.status()) || "critical".equals(row.status()))
                .findFirst();
    }

    private MetricRiskDashboardResponse.TokenCorrelationDto buildTokenCorrelation(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> rows
    ) {
        List<MetricRiskDashboardResponse.TokenCorrelationPointDto> points = rows.stream()
                .filter(row -> row.rawValue() != null)
                .filter(row -> totalTokens(row) != null && totalTokens(row) > 0)
                .sorted(Comparator.comparing(this::timestamp, Comparator.nullsLast(Comparator.naturalOrder())))
                .map(row -> MetricRiskDashboardResponse.TokenCorrelationPointDto.builder()
                        .runId(row.runId())
                        .timestamp(timestamp(row))
                        .agentName(row.agentName())
                        .modelName(modelName(row))
                        .latencyValue(scale(row.rawValue(), 6))
                        .formattedLatencyValue(formatMetricValue(row.rawValue(), metric))
                        .totalTokens(totalTokens(row))
                        .inputTokens(inputTokens(row))
                        .outputTokens(outputTokens(row))
                        .status(status(metric, row.rawValue()))
                        .inspectorPath(runInspectorPath(row, metric.getCode(), null))
                        .build())
                .limit(500)
                .toList();
        boolean sufficientData = points.size() >= 3;
        BigDecimal coefficient = sufficientData ? spearmanCorrelation(points) : null;
        String explanation;
        if (!sufficientData) {
            explanation = "Недостаточно запусков с токенами для надежной корреляции.";
        } else if (coefficient == null) {
            explanation = "Корреляция не рассчитана из-за одинаковых значений токенов или задержки.";
        } else if (coefficient.abs().compareTo(new BigDecimal("0.45")) >= 0) {
            explanation = "Есть заметная связь между объемом токенов и задержкой; это гипотеза для проверки, а не доказанная причина.";
        } else {
            explanation = "Сильной связи между токенами и задержкой в выбранном периоде не видно.";
        }
        return MetricRiskDashboardResponse.TokenCorrelationDto.builder()
                .coefficientType("spearman")
                .coefficient(scale(coefficient, 4))
                .formattedCoefficient(coefficient == null ? null : scale(coefficient, 2).toPlainString())
                .sampleSize(points.size())
                .sufficientData(sufficientData)
                .explanation(explanation)
                .points(points)
                .build();
    }

    private BigDecimal spearmanCorrelation(List<MetricRiskDashboardResponse.TokenCorrelationPointDto> points) {
        List<BigDecimal> tokenValues = points.stream()
                .map(point -> BigDecimal.valueOf(point.totalTokens()))
                .toList();
        List<BigDecimal> latencyValues = points.stream()
                .map(MetricRiskDashboardResponse.TokenCorrelationPointDto::latencyValue)
                .toList();
        return pearson(ranks(tokenValues), ranks(latencyValues));
    }

    private List<BigDecimal> ranks(List<BigDecimal> values) {
        List<Integer> order = new ArrayList<>();
        for (int index = 0; index < values.size(); index++) {
            order.add(index);
        }
        order.sort(Comparator.comparing(values::get));
        BigDecimal[] ranks = new BigDecimal[values.size()];
        int index = 0;
        while (index < order.size()) {
            int end = index + 1;
            while (end < order.size() && values.get(order.get(end)).compareTo(values.get(order.get(index))) == 0) {
                end++;
            }
            BigDecimal averageRank = BigDecimal.valueOf(index + end + 1)
                    .divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP);
            for (int cursor = index; cursor < end; cursor++) {
                ranks[order.get(cursor)] = averageRank;
            }
            index = end;
        }
        return List.of(ranks);
    }

    private BigDecimal pearson(List<BigDecimal> left, List<BigDecimal> right) {
        if (left.size() != right.size() || left.size() < 2) {
            return null;
        }
        BigDecimal leftAverage = average(left);
        BigDecimal rightAverage = average(right);
        if (leftAverage == null || rightAverage == null) {
            return null;
        }
        double numerator = 0.0d;
        double leftDenominator = 0.0d;
        double rightDenominator = 0.0d;
        for (int index = 0; index < left.size(); index++) {
            double leftDelta = left.get(index).subtract(leftAverage).doubleValue();
            double rightDelta = right.get(index).subtract(rightAverage).doubleValue();
            numerator += leftDelta * rightDelta;
            leftDenominator += leftDelta * leftDelta;
            rightDenominator += rightDelta * rightDelta;
        }
        double denominator = Math.sqrt(leftDenominator * rightDenominator);
        if (denominator == 0.0d) {
            return null;
        }
        return BigDecimal.valueOf(numerator / denominator);
    }

    private MetricRiskDashboardResponse.AnalysisPanelDto buildAnalysisPanel(
            AgentOpsMetricDefinition metric,
            List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies,
            List<MetricRiskDashboardResponse.BreakdownRowDto> agentBreakdown,
            List<MetricRiskDashboardResponse.BreakdownRowDto> modelBreakdown,
            MetricRiskDashboardResponse.TokenCorrelationDto tokenCorrelation,
            List<MetricRiskDashboardResponse.RecommendedActionDto> actions,
            List<MetricRiskDashboardResponse.RelatedMetricDto> relatedMetrics
    ) {
        return MetricRiskDashboardResponse.AnalysisPanelDto.builder()
                .detectedAnomalies(analysisInsightsFromAnomalies(anomalies))
                .affectedAgents(affectedEntities("agent", agentBreakdown))
                .affectedModels(affectedEntities("model", modelBreakdown))
                .possibleCauses(possibleCauses(metric, agentBreakdown, modelBreakdown, tokenCorrelation))
                .recommendedActions(actions == null ? List.of() : actions)
                .relatedLinks(relatedLinks(relatedMetrics))
                .build();
    }

    private List<MetricRiskDashboardResponse.AnalysisInsightDto> analysisInsightsFromAnomalies(
            List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies
    ) {
        return (anomalies == null ? List.<MetricRiskDashboardResponse.MetricAnomalyDto>of() : anomalies).stream()
                .map(anomaly -> {
                    Map<String, Object> context = new LinkedHashMap<>();
                    putIfPresent(context, "segmentType", anomaly.segmentType());
                    putIfPresent(context, "segmentName", anomaly.segmentName());
                    return MetricRiskDashboardResponse.AnalysisInsightDto.builder()
                            .code(anomaly.code())
                            .title(anomaly.title())
                            .description(anomaly.explanation())
                            .severity(anomaly.severity())
                            .context(context)
                            .build();
                })
                .toList();
    }

    private List<MetricRiskDashboardResponse.AffectedEntityDto> affectedEntities(
            String entityType,
            List<MetricRiskDashboardResponse.BreakdownRowDto> rows
    ) {
        return (rows == null ? List.<MetricRiskDashboardResponse.BreakdownRowDto>of() : rows).stream()
                .filter(row -> "warning".equals(row.status()) || "critical".equals(row.status()))
                .limit(5)
                .map(row -> MetricRiskDashboardResponse.AffectedEntityDto.builder()
                        .entityType(entityType)
                        .code(row.code())
                        .name(row.name())
                        .impactValue(row.currentValue())
                        .formattedImpactValue(row.formattedCurrentValue())
                        .delta(row.delta())
                        .formattedDelta(row.formattedDeltaPercent() == null ? row.formattedDelta() : row.formattedDeltaPercent())
                        .runCount(row.runCount())
                        .sharePercent(row.runSharePercent())
                        .formattedSharePercent(row.formattedRunSharePercent())
                        .status(row.status())
                        .drillDownParams(row.drillDownParams())
                        .build())
                .toList();
    }

    private List<MetricRiskDashboardResponse.AnalysisInsightDto> possibleCauses(
            AgentOpsMetricDefinition metric,
            List<MetricRiskDashboardResponse.BreakdownRowDto> agentBreakdown,
            List<MetricRiskDashboardResponse.BreakdownRowDto> modelBreakdown,
            MetricRiskDashboardResponse.TokenCorrelationDto tokenCorrelation
    ) {
        List<MetricRiskDashboardResponse.AnalysisInsightDto> causes = new ArrayList<>();
        firstProblemBreakdown(agentBreakdown).ifPresent(row -> causes.add(analysisInsight(
                "agent_hotspot",
                "Медленные запуски концентрируются на агенте " + row.name(),
                "Проверьте последние изменения версии, промпта и входного контекста агента.",
                row.status(),
                Map.of("agentName", row.name(), "runCount", row.runCount())
        )));
        firstProblemBreakdown(modelBreakdown).ifPresent(row -> causes.add(analysisInsight(
                "model_hotspot",
                "Медленные запуски концентрируются на модели " + row.name(),
                "Проверьте задержку провайдера, лимиты и долю запросов этой модели в выбранном периоде.",
                row.status(),
                Map.of("modelName", row.name(), "runCount", row.runCount())
        )));
        if (tokenCorrelation != null && tokenCorrelation.coefficient() != null
                && tokenCorrelation.coefficient().compareTo(new BigDecimal("0.45")) >= 0) {
            causes.add(analysisInsight(
                    "token_latency_correlation",
                    "Задержка растет вместе с количеством токенов",
                    "Оптимизируйте контекст извлечения, промпт и кеширование длинных ответов.",
                    "medium",
                    Map.of("coefficient", tokenCorrelation.formattedCoefficient(), "sampleSize", tokenCorrelation.sampleSize())
            ));
        }
        if (isLatencyMetric(metric) && causes.isEmpty()) {
            causes.add(analysisInsight(
                    "trace_level_bottleneck",
                    "Причину нужно уточнить по трейсам",
                    "Откройте самые медленные запуски и проверьте длительность вызовов языковой модели, вызовов инструментов и постобработки.",
                    "low",
                    Map.of("metricCode", metric.getCode())
            ));
        }
        return causes;
    }

    private MetricRiskDashboardResponse.AnalysisInsightDto analysisInsight(
            String code,
            String title,
            String description,
            String severity,
            Map<String, Object> context
    ) {
        return MetricRiskDashboardResponse.AnalysisInsightDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .severity(severity)
                .context(context)
                .build();
    }

    private List<MetricRiskDashboardResponse.RelatedLinkDto> relatedLinks(
            List<MetricRiskDashboardResponse.RelatedMetricDto> relatedMetrics
    ) {
        List<MetricRiskDashboardResponse.RelatedLinkDto> links = new ArrayList<>();
        for (MetricRiskDashboardResponse.RelatedMetricDto relatedMetric : relatedMetrics == null ? List.<MetricRiskDashboardResponse.RelatedMetricDto>of() : relatedMetrics) {
            if (relatedMetric.metricCode() != null) {
                links.add(MetricRiskDashboardResponse.RelatedLinkDto.builder()
                        .code("metric_" + relatedMetric.metricCode())
                        .title(defaultString(relatedMetric.metricName(), relatedMetric.metricCode()))
                        .type("metric")
                        .path("/agentops/metrics/" + urlEncode(relatedMetric.metricCode()) + "/risk-dashboard")
                        .build());
            }
        }
        return links;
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
            List<MetricResultRow> baselineRows,
            MetricRiskDashboardResponse.DistributionDto distribution,
            List<MetricRiskDashboardResponse.BreakdownRowDto> agentBreakdown,
            List<MetricRiskDashboardResponse.BreakdownRowDto> modelBreakdown,
            List<MetricRiskDashboardResponse.BreakdownRowDto> scenarioPackageBreakdown
    ) {
        List<MetricRiskDashboardResponse.MetricAnomalyDto> anomalies = new ArrayList<>();
        BigDecimal baseline = aggregate(metric, baselineRows);
        for (MetricRiskDashboardResponse.BreakdownRowDto row : agentBreakdown) {
            if (isAnomalous(metric, row.currentValue(), row.baselineValue())) {
                anomalies.add(anomaly(metric, "agent_spike_" + normalizedSegment(row.name()), "Рост риска по агенту",
                        "agent", row.name(), row.currentValue(), row.baselineValue(), metric.getWarnThreshold()));
            }
        }
        for (MetricRiskDashboardResponse.BreakdownRowDto row : modelBreakdown) {
            if (isAnomalous(metric, row.currentValue(), row.baselineValue())) {
                anomalies.add(anomaly(metric, "model_spike_" + normalizedSegment(row.name()), "Рост риска по модели",
                        "model", row.name(), row.currentValue(), row.baselineValue(), metric.getWarnThreshold()));
            }
        }
        for (MetricRiskDashboardResponse.BreakdownRowDto row : scenarioPackageBreakdown) {
            if (isAnomalous(metric, row.currentValue(), row.baselineValue())) {
                anomalies.add(anomaly(metric, "scenario_package_spike_" + normalizedSegment(row.code()), "Рост риска по сценарному набору",
                        "scenario_package", row.name(), row.currentValue(), row.baselineValue(), metric.getWarnThreshold()));
            }
        }
        BigDecimal current = aggregate(metric, currentRows);
        if (isAnomalous(metric, current, baseline)) {
            anomalies.add(anomaly(metric, "period_spike", "Рост риска за период", "period", "current_period", current, baseline, metric.getWarnThreshold()));
        }
        criticalTailAnomaly(metric, currentRows).ifPresent(anomalies::add);
        bucketSpikeAnomaly(metric, currentRows, baselineRows, distribution).ifPresent(anomalies::add);
        sustainedWarningAnomaly(metric, currentRows).ifPresent(anomalies::add);
        return anomalies.stream()
                .sorted(Comparator
                        .comparingInt(this::anomalyRank)
                        .thenComparing(this::anomalyImpact, Comparator.reverseOrder()))
                .limit(10)
                .toList();
    }

    private Optional<MetricRiskDashboardResponse.MetricAnomalyDto> sustainedWarningAnomaly(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> currentRows
    ) {
        if (!isLatencyMetric(metric) || currentRows.size() < 3) {
            return Optional.empty();
        }
        long warningRows = currentRows.stream()
                .filter(row -> isBeyondWarningThreshold(metric, row.rawValue()) || isFail(metric, row.rawValue()))
                .count();
        if (warningRows < 3 || warningRows < Math.ceil(currentRows.size() * 0.25d)) {
            return Optional.empty();
        }
        BigDecimal current = aggregate(metric, currentRows);
        String explanation = "В периоде найден устойчивый хвост задержки: " + warningRows
                + " запусков пересекли порог предупреждения " + formatMetricValue(metric.getWarnThreshold(), metric) + ".";
        return Optional.of(anomaly(
                metric,
                "sustained_latency_warning",
                "Устойчивый рост p95-задержки",
                "period",
                "current_period",
                current,
                metric.getWarnThreshold(),
                metric.getWarnThreshold(),
                explanation
        ));
    }

    private Optional<MetricRiskDashboardResponse.MetricAnomalyDto> criticalTailAnomaly(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> currentRows
    ) {
        List<MetricResultRow> criticalRows = currentRows.stream()
                .filter(row -> isFail(metric, row.rawValue()))
                .toList();
        if (criticalRows.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal maxCriticalValue = criticalRows.stream()
                .map(MetricResultRow::rawValue)
                .filter(Objects::nonNull)
                .max(BigDecimal::compareTo)
                .orElse(null);
        String explanation = "Найдено " + criticalRows.size() + " запусков выше критического порога "
                + formatMetricValue(metric.getFailThreshold(), metric) + "; максимальный риск "
                + formatMetricValue(maxCriticalValue, metric) + ".";
        return Optional.of(anomaly(
                metric,
                "critical_tail_runs",
                "Запуски выше критического порога",
                "bucket",
                "above_critical",
                maxCriticalValue,
                metric.getFailThreshold(),
                metric.getFailThreshold(),
                explanation
        ));
    }

    private Optional<MetricRiskDashboardResponse.MetricAnomalyDto> bucketSpikeAnomaly(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> currentRows,
            List<MetricResultRow> baselineRows,
            MetricRiskDashboardResponse.DistributionDto distribution
    ) {
        if (currentRows.isEmpty() || distribution == null || distribution.buckets() == null) {
            return Optional.empty();
        }
        long currentCritical = currentRows.stream()
                .filter(row -> isFail(metric, row.rawValue()))
                .count();
        if (currentCritical == 0) {
            return Optional.empty();
        }
        long baselineCritical = baselineRows.stream()
                .filter(row -> isFail(metric, row.rawValue()))
                .count();
        BigDecimal currentRate = ratio(currentCritical, currentRows.size());
        BigDecimal baselineRate = ratio(baselineCritical, baselineRows.size());
        if (baselineRate != null && currentRate.compareTo(baselineRate) <= 0) {
            return Optional.empty();
        }
        String explanation = "Диапазон выше критического содержит " + formatPercentValue(currentRate)
                + " запусков периода против " + formatPercentValue(baselineRate)
                + " на базовой линии.";
        return Optional.of(anomaly(
                metric,
                "bucket_spike_above_critical",
                "Всплеск критического диапазона",
                "bucket",
                "above_critical",
                currentRate,
                baselineRate,
                metric.getFailThreshold(),
                explanation
        ));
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
        String comparison = lowerIsBetter(metric) ? "выше" : "ниже";
        String explanation = "Фактическое значение " + formatMetricValue(actual, metric)
                + " " + comparison + " базовой линии " + formatMetricValue(baseline, metric)
                + " и требует внимания.";
        return anomaly(metric, code, title, segmentType, segmentName, actual, baseline, threshold, explanation);
    }

    private MetricRiskDashboardResponse.MetricAnomalyDto anomaly(
            AgentOpsMetricDefinition metric,
            String code,
            String title,
            String segmentType,
            String segmentName,
            BigDecimal actual,
            BigDecimal baseline,
            BigDecimal threshold,
            String explanation
    ) {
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
                .drillDownParams(anomalyDrillDownParams(metric, code, segmentType, segmentName))
                .build();
    }

    private Map<String, String> anomalyDrillDownParams(
            AgentOpsMetricDefinition metric,
            String code,
            String segmentType,
            String segmentName
    ) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("metricCode", metric.getCode());
        params.put("anomalyCode", code);
        if ("agent".equals(segmentType) && segmentName != null) {
            params.put("agentName", segmentName);
        } else if ("model".equals(segmentType) && segmentName != null) {
            params.put("modelName", segmentName);
        } else if ("scenario_package".equals(segmentType) && segmentName != null) {
            params.put("scenarioPackageCode", segmentName);
        } else if ("bucket".equals(segmentType) && segmentName != null) {
            params.put("bucketCode", segmentName);
        }
        if ("critical_tail_runs".equals(code) || normalizeCode(segmentName).contains("critical")) {
            params.put("criticalOnly", "true");
        }
        return params;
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

    private AgentOpsMetricThresholdProfile selectThresholdProfile(
            List<AgentOpsMetricThresholdProfile> profiles,
            String environment
    ) {
        List<AgentOpsMetricThresholdProfile> safeProfiles = profiles == null ? List.of() : profiles;
        if (safeProfiles.isEmpty()) {
            return null;
        }
        String requested = normalizeCode(environment);
        if (!requested.isBlank()) {
            Optional<AgentOpsMetricThresholdProfile> exact = safeProfiles.stream()
                    .filter(profile -> requested.equals(normalizeCode(profile.getProfileCode())))
                    .findFirst();
            if (exact.isPresent()) {
                return exact.get();
            }
        }
        return safeProfiles.stream()
                .filter(profile -> "production".equals(normalizeCode(profile.getProfileCode())))
                .findFirst()
                .orElseGet(() -> safeProfiles.stream()
                        .sorted(Comparator.comparing(AgentOpsMetricThresholdProfile::getProfileCode, Comparator.nullsLast(String::compareToIgnoreCase)))
                        .findFirst()
                        .orElse(null));
    }

    private void applyThresholdProfile(AgentOpsMetricDefinition metric, AgentOpsMetricThresholdProfile profile) {
        if (metric == null || profile == null) {
            return;
        }
        if (profile.getPassThreshold() != null) {
            metric.setPassThreshold(profile.getPassThreshold());
        }
        if (profile.getWarnThreshold() != null) {
            metric.setWarnThreshold(profile.getWarnThreshold());
        }
        if (profile.getFailThreshold() != null) {
            metric.setFailThreshold(profile.getFailThreshold());
        }
        metric.setDefaultHardGate(profile.isHardGate());
        if (profile.getNormalization() != null && !profile.getNormalization().isBlank()) {
            metric.setNormalization(profile.getNormalization());
        }
    }

    private MetricRiskDashboardResponse.ThresholdProfileDto thresholdProfile(
            AgentOpsMetricDefinition metric,
            AgentOpsMetricThresholdProfile profile
    ) {
        return MetricRiskDashboardResponse.ThresholdProfileDto.builder()
                .profileId(profile == null ? null : profile.getId())
                .profileCode(profile == null ? "default" : profile.getProfileCode())
                .profileLabel(profile == null ? "Базовые пороги метрики" : readableCode(profile.getProfileCode()))
                .target(metric.getPassThreshold())
                .warning(metric.getWarnThreshold())
                .critical(metric.getFailThreshold())
                .formattedTarget(formatMetricValue(metric.getPassThreshold(), metric))
                .formattedWarning(formatMetricValue(metric.getWarnThreshold(), metric))
                .formattedCritical(formatMetricValue(metric.getFailThreshold(), metric))
                .hardGate(metric.isDefaultHardGate())
                .normalization(metric.getNormalization())
                .source(profile == null ? "metric_definition" : "threshold_profile")
                .build();
    }

    private List<MetricRiskDashboardResponse.VersionComparisonDto> buildVersionComparison(
            AgentOpsMetricDefinition metric,
            List<MetricResultRow> currentRows,
            List<MetricResultRow> baselineRows
    ) {
        Map<String, List<MetricResultRow>> currentByVersion = groupByVersion(currentRows);
        Map<String, List<MetricResultRow>> baselineByVersion = groupByVersion(baselineRows);
        Comparator<BigDecimal> valueComparator = lowerIsBetter(metric)
                ? Comparator.reverseOrder()
                : Comparator.naturalOrder();
        return currentByVersion.entrySet().stream()
                .map(entry -> {
                    List<MetricResultRow> rows = entry.getValue();
                    BigDecimal current = aggregate(metric, rows);
                    BigDecimal baseline = aggregate(metric, baselineByVersion.getOrDefault(entry.getKey(), List.of()));
                    BigDecimal delta = delta(current, baseline);
                    BigDecimal deltaPercent = deltaPercent(current, baseline);
                    MetricResultRow first = rows.stream().findFirst().orElse(null);
                    UUID versionId = first == null ? null : first.modelVersionId();
                    String versionLabel = first == null ? entry.getKey() : defaultString(first.modelName(), versionId == null ? "Без версии" : versionId.toString());
                    Map<String, String> drillDown = new LinkedHashMap<>();
                    drillDown.put("metricCode", metric.getCode());
                    if (versionId != null) {
                        drillDown.put("modelVersionId", versionId.toString());
                    } else if (versionLabel != null) {
                        drillDown.put("modelName", versionLabel);
                    }
                    return MetricRiskDashboardResponse.VersionComparisonDto.builder()
                            .modelVersionId(versionId)
                            .versionLabel(versionLabel)
                            .currentValue(scale(current, 6))
                            .formattedCurrentValue(formatMetricValue(current, metric))
                            .baselineValue(scale(baseline, 6))
                            .formattedBaselineValue(formatMetricValue(baseline, metric))
                            .delta(scale(delta, 6))
                            .formattedDelta(formatDelta(delta, metric))
                            .deltaPercent(scale(deltaPercent, 2))
                            .formattedDeltaPercent(formatSignedPercent(deltaPercent))
                            .deltaDirection(deltaDirection(delta, lowerIsBetter(metric)))
                            .status(status(metric, current))
                            .runCount(rows.size())
                            .drillDownParams(drillDown)
                            .build();
                })
                .sorted(Comparator
                        .comparing(MetricRiskDashboardResponse.VersionComparisonDto::currentValue, Comparator.nullsLast(valueComparator))
                        .thenComparing(MetricRiskDashboardResponse.VersionComparisonDto::versionLabel, Comparator.nullsLast(String::compareToIgnoreCase)))
                .limit(10)
                .toList();
    }

    private Map<String, List<MetricResultRow>> groupByVersion(List<MetricResultRow> rows) {
        return (rows == null ? List.<MetricResultRow>of() : rows).stream()
                .collect(Collectors.groupingBy(
                        row -> row.modelVersionId() == null ? "model:" + defaultString(modelName(row), "unknown") : row.modelVersionId().toString(),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
    }

    private MetricRiskDashboardResponse.DataQualityDto dataQuality(
            List<MetricResultRow> currentAttempts,
            List<MetricResultRow> baselineAttempts,
            List<SourceSignalRow> signals
    ) {
        List<MetricResultRow> safeCurrentAttempts = currentAttempts == null ? List.of() : currentAttempts;
        List<MetricResultRow> safeBaselineAttempts = baselineAttempts == null ? List.of() : baselineAttempts;
        List<MetricResultRow> measuredCurrent = measuredRows(safeCurrentAttempts);
        List<MetricResultRow> measuredBaseline = measuredRows(safeBaselineAttempts);
        List<SourceSignalRow> safeSignals = signals == null ? List.of() : signals;
        Optional<OffsetDateTime> latestMetricAt = measuredCurrent.stream()
                .map(this::timestamp)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
        Optional<OffsetDateTime> latestAttemptAt = safeCurrentAttempts.stream()
                .map(this::calculationTimestamp)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
        Optional<OffsetDateTime> latestSignalAt = safeSignals.stream()
                .map(SourceSignalRow::lastSeenAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
        int missingCurrentValues = safeCurrentAttempts.size() - measuredCurrent.size();
        int missingBaselineValues = safeBaselineAttempts.size() - measuredBaseline.size();
        long staleSignals = safeSignals.stream()
                .filter(signal -> signal.freshnessSeconds() != null && signal.freshnessSeconds() > Duration.ofDays(1).toSeconds()
                        || signal.lastSeenAt() != null && Duration.between(signal.lastSeenAt().toInstant(), Instant.now()).compareTo(Duration.ofDays(1)) > 0)
                .count();
        long missingSignals = safeSignals.stream()
                .filter(signal -> signal.missingRate() != null && signal.missingRate().compareTo(new BigDecimal("0.05")) > 0
                        || normalizeCode(signal.qualityStatus()).contains("missing")
                        || normalizeCode(signal.qualityStatus()).contains("insufficient")
                        || normalizeCode(signal.qualityStatus()).contains("unhealthy"))
                .count();
        List<MetricRiskDashboardResponse.CollectionIssueDto> collectionIssues = safeCurrentAttempts.stream()
                .filter(row -> row.rawValue() == null)
                .collect(Collectors.groupingBy(
                        row -> defaultString(row.missingDataReason(), "Причина отсутствия значения не указана."),
                        LinkedHashMap::new,
                        Collectors.counting()
                ))
                .entrySet()
                .stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry::getKey))
                .map(entry -> MetricRiskDashboardResponse.CollectionIssueDto.builder()
                        .reason(entry.getKey())
                        .count(Math.toIntExact(entry.getValue()))
                        .build())
                .toList();
        List<String> warnings = new ArrayList<>();
        if (safeCurrentAttempts.isEmpty()) {
            warnings.add("За выбранный период попыток расчёта метрики не было.");
        } else if (measuredCurrent.isEmpty()) {
            int attemptCount = safeCurrentAttempts.size();
            warnings.add("За выбранный период "
                    + ("попытка".equals(attemptNoun(attemptCount)) ? "была " : "было ")
                    + attemptCount + " " + attemptNoun(attemptCount)
                    + " расчёта, но ни одна не дала числового значения.");
        } else if (missingCurrentValues > 0) {
            warnings.add(missingCurrentValues + " из " + safeCurrentAttempts.size()
                    + " попыток расчёта завершились без числового значения.");
        }
        if (measuredBaseline.isEmpty()) {
            warnings.add(safeBaselineAttempts.isEmpty()
                    ? "В базовом периоде попыток расчёта не было."
                    : "В базовом периоде нет ни одного числового значения.");
        }
        if (safeSignals.isEmpty()) {
            warnings.add("Нет связанных исходных сигналов.");
        }
        if (staleSignals > 0) {
            warnings.add("Есть устаревшие исходные сигналы: " + staleSignals + ".");
        }
        if (missingSignals > 0) {
            warnings.add("Есть сигналы с пропусками или низким качеством: " + missingSignals + ".");
        }
        String status;
        if (measuredCurrent.isEmpty()) {
            status = "no_data";
        } else if (staleSignals > 0) {
            status = "stale_data";
        } else if (measuredBaseline.isEmpty()
                || safeSignals.isEmpty()
                || missingSignals > 0
                || missingCurrentValues > 0
                || measuredCurrent.size() < 5) {
            status = "partial_data";
        } else {
            status = "full_data";
        }
        return MetricRiskDashboardResponse.DataQualityDto.builder()
                .status(status)
                .currentSamples(measuredCurrent.size())
                .baselineSamples(measuredBaseline.size())
                .currentAttempts(safeCurrentAttempts.size())
                .baselineAttempts(safeBaselineAttempts.size())
                .missingCurrentValues(missingCurrentValues)
                .missingBaselineValues(missingBaselineValues)
                .sourceSignalCount(safeSignals.size())
                .staleSignalCount((int) staleSignals)
                .missingSignalCount((int) missingSignals)
                .latestMetricAt(latestMetricAt.orElse(null))
                .latestAttemptAt(latestAttemptAt.orElse(null))
                .latestSignalAt(latestSignalAt.orElse(null))
                .collectionIssues(collectionIssues)
                .warnings(warnings)
                .build();
    }

    private MetricRiskDashboardResponse.HardGateDto hardGate(AgentOpsMetricDefinition metric, BigDecimal value) {
        boolean enabled = metric.isDefaultHardGate();
        boolean evaluated = value != null;
        boolean passed = !enabled || evaluated && !isFail(metric, value);
        String reason;
        if (!enabled) {
            reason = "Контрольный порог для метрики отключен.";
        } else if (!evaluated) {
            reason = "Нет числового значения за период; контрольный порог не оценён.";
        } else if (passed) {
            reason = "Контрольный порог пройден: значение ниже критического порога.";
        } else {
            reason = "Значение метрики пересекло критический порог и блокирует релиз.";
        }
        return MetricRiskDashboardResponse.HardGateDto.builder()
                .enabled(enabled)
                .evaluated(evaluated)
                .passed(passed)
                .failThreshold(metric.getFailThreshold())
                .formattedFailThreshold(formatMetricValue(metric.getFailThreshold(), metric))
                .reason(reason)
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
            reasons.add("Значение пересекло критический порог и активирует контрольный порог.");
        } else if (isBeyondWarningThreshold(metric, currentValue)) {
            reasons.add("Значение пересекло порог предупреждения, но пока ниже критического порога.");
        } else if (isBeyondTarget(metric, currentValue)) {
            reasons.add("Значение выше целевого порога, но ниже порога предупреждения; статус предупреждения отражает выход из целевой зоны.");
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
        return crossedThreshold(metric, value, metric.getFailThreshold());
    }

    private boolean isWarning(AgentOpsMetricDefinition metric, BigDecimal value) {
        return isBeyondTarget(metric, value);
    }

    private boolean isBeyondTarget(AgentOpsMetricDefinition metric, BigDecimal value) {
        BigDecimal targetThreshold = metric.getPassThreshold() == null ? metric.getWarnThreshold() : metric.getPassThreshold();
        if (value == null || targetThreshold == null) {
            return false;
        }
        return crossedThreshold(metric, value, targetThreshold);
    }

    private boolean isBeyondWarningThreshold(AgentOpsMetricDefinition metric, BigDecimal value) {
        if (value == null || metric.getWarnThreshold() == null) {
            return false;
        }
        return crossedThreshold(metric, value, metric.getWarnThreshold());
    }

    private boolean crossedThreshold(AgentOpsMetricDefinition metric, BigDecimal value, BigDecimal threshold) {
        if (value == null || threshold == null) {
            return false;
        }
        return lowerIsBetter(metric)
                ? value.compareTo(threshold) > 0
                : value.compareTo(threshold) < 0;
    }

    private boolean lowerIsBetter(AgentOpsMetricDefinition metric) {
        return LOWER_IS_BETTER_DIRECTIONS.contains(normalizeCode(metric.getDirection()));
    }

    private boolean isLatencyMetric(AgentOpsMetricDefinition metric) {
        if (metric == null) {
            return false;
        }
        String code = normalizeCode(metric.getCode());
        String unit = normalizeCode(metric.getUnit());
        return code.contains("latency") && ("sec".equals(unit) || "s".equals(unit) || "seconds".equals(unit));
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

    private BigDecimal ratio(long count, long total) {
        if (total <= 0) {
            return null;
        }
        return BigDecimal.valueOf(count)
                .divide(BigDecimal.valueOf(total), 6, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private BigDecimal delta(BigDecimal current, BigDecimal baseline) {
        return current == null || baseline == null ? null : current.subtract(baseline).stripTrailingZeros();
    }

    private BigDecimal deltaPercent(BigDecimal current, BigDecimal baseline) {
        if (current == null || baseline == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return current.subtract(baseline)
                .multiply(BigDecimal.valueOf(100))
                .divide(baseline.abs(), 6, RoundingMode.HALF_UP)
                .stripTrailingZeros();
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
            return scale(value, 2).toPlainString() + " s";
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
        if (delta.compareTo(BigDecimal.ZERO) == 0) {
            return formatMetricValue(BigDecimal.ZERO, metric);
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

    private String formatSignedPercent(BigDecimal value) {
        if (value == null) {
            return null;
        }
        String formatted = scale(value.abs(), 1).toPlainString() + "%";
        if (value.compareTo(BigDecimal.ZERO) == 0) {
            return formatted;
        }
        return (value.compareTo(BigDecimal.ZERO) > 0 ? "+" : "-") + formatted;
    }

    private String normalizedRunStatus(MetricResultRow row) {
        String status = normalizeCode(row.status());
        if (row.rawValue() == null || status.contains("no_data") || status.contains("not_evaluated")) {
            return "no_data";
        }
        if (status.contains("fail") || status.contains("critical") || status.contains("block")) {
            return "failed";
        }
        if (status.contains("warn") || status.contains("attention")) {
            return "warning";
        }
        return "passed";
    }

    private String runComment(AgentOpsMetricDefinition metric, MetricResultRow row) {
        if (row.missingDataReason() != null && !row.missingDataReason().isBlank()) {
            return row.missingDataReason();
        }
        Map<String, Object> provenance = safeJsonMap(row.provenance());
        Optional<String> explicitComment = Optional.ofNullable(provenance.get("comment"))
                .or(() -> Optional.ofNullable(provenance.get("reason")))
                .map(Object::toString)
                .filter(value -> !value.isBlank());
        if (explicitComment.isPresent()) {
            return explicitComment.get();
        }
        List<String> reasons = new ArrayList<>();
        Optional<BigDecimal> unsupportedCount = numericField(row, "unsupportedClaimCount", "unsupported_claim_count", "unsupportedClaims", "unsupported_claims");
        Optional<BigDecimal> unsupportedRate = numericField(row, "unsupportedClaimRate", "unsupported_claim_rate", "hallucinationRate", "hallucination_rate");
        Optional<BigDecimal> factualConsistency = numericField(row, "factualConsistencyScore", "factual_consistency_score", "factualConsistency", "factual_consistency");
        Optional<BigDecimal> attributionScore = numericField(row, "sourceAttributionScore", "source_attribution_score", "attributionScore", "attribution_score");
        Optional<Boolean> contradiction = booleanField(row, "contradictionFlag", "contradiction_flag", "hasContradiction", "has_contradiction");
        unsupportedCount
                .filter(value -> value.compareTo(BigDecimal.ZERO) > 0)
                .ifPresent(value -> reasons.add("неподтвержденные утверждения: " + value.stripTrailingZeros().toPlainString()));
        unsupportedRate
                .filter(value -> value.compareTo(BigDecimal.ZERO) > 0)
                .ifPresent(value -> reasons.add("доля неподтвержденных утверждений " + formatMetricValue(value, metric)));
        contradiction
                .filter(Boolean::booleanValue)
                .ifPresent(value -> reasons.add("обнаружено противоречие"));
        factualConsistency
                .filter(value -> value.compareTo(new BigDecimal("0.80")) < 0)
                .ifPresent(value -> reasons.add("низкая фактическая согласованность " + formatPercentValue(value)));
        attributionScore
                .filter(value -> value.compareTo(new BigDecimal("0.80")) < 0)
                .ifPresent(value -> reasons.add("слабая атрибуция источников " + formatPercentValue(value)));
        if (!reasons.isEmpty()) {
            return String.join("; ", reasons);
        }
        if (isFail(metric, row.rawValue())) {
            return "Значение запуска выше критического порога; откройте инспектор для проверки доказательств.";
        }
        if (isWarning(metric, row.rawValue())) {
            return "Значение запуска выше целевого порога; проверьте привязку к знаниям и фактическую согласованность.";
        }
        return null;
    }

    private String modelName(MetricResultRow row) {
        if (row == null) {
            return null;
        }
        if (row.modelName() != null && !row.modelName().isBlank()) {
            return row.modelName().trim();
        }
        return textField(row, "model", "modelName", "model_name")
                .orElse(null);
    }

    private Integer totalTokens(MetricResultRow row) {
        if (row == null) {
            return null;
        }
        if (row.totalTokens() != null) {
            return row.totalTokens();
        }
        Optional<BigDecimal> explicitTotal = numericField(row, "totalTokens", "total_tokens");
        if (explicitTotal.isPresent()) {
            return explicitTotal.get().intValue();
        }
        Integer input = inputTokens(row);
        Integer output = outputTokens(row);
        if (input != null || output != null) {
            return (input == null ? 0 : input) + (output == null ? 0 : output);
        }
        return null;
    }

    private Integer inputTokens(MetricResultRow row) {
        if (row == null) {
            return null;
        }
        if (row.inputTokens() != null) {
            return row.inputTokens();
        }
        return numericField(row, "inputTokens", "input_tokens", "promptTokens", "prompt_tokens")
                .map(BigDecimal::intValue)
                .orElse(null);
    }

    private Integer outputTokens(MetricResultRow row) {
        if (row == null) {
            return null;
        }
        if (row.outputTokens() != null) {
            return row.outputTokens();
        }
        return numericField(row, "outputTokens", "output_tokens", "completionTokens", "completion_tokens")
                .map(BigDecimal::intValue)
                .orElse(null);
    }

    private List<String> runTags(MetricResultRow row) {
        return jsonField(row, "tags", "labels")
                .map(this::toStringList)
                .orElse(List.of());
    }

    private List<String> toStringList(Object value) {
        if (value instanceof Iterable<?> iterable) {
            List<String> result = new ArrayList<>();
            for (Object item : iterable) {
                if (item != null && !item.toString().isBlank()) {
                    result.add(item.toString());
                }
            }
            return result;
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text.split(",")).stream()
                    .map(String::trim)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        return List.of();
    }

    private List<MetricResultRow> filterRowsByModel(List<MetricResultRow> rows, String modelName) {
        String filter = modelName == null ? "" : modelName.trim().toLowerCase(Locale.ROOT);
        if (filter.isBlank()) {
            return rows == null ? List.of() : rows;
        }
        return (rows == null ? List.<MetricResultRow>of() : rows).stream()
                .filter(row -> {
                    String rowModelName = modelName(row);
                    return rowModelName != null && rowModelName.toLowerCase(Locale.ROOT).contains(filter);
                })
                .toList();
    }

    private Map<String, List<MetricResultRow>> filterRowsByModel(Map<String, List<MetricResultRow>> rowsByMetric, String modelName) {
        if (rowsByMetric == null || rowsByMetric.isEmpty()) {
            return Map.of();
        }
        String filter = modelName == null ? "" : modelName.trim();
        if (filter.isBlank()) {
            return rowsByMetric;
        }
        return rowsByMetric.entrySet().stream()
                .collect(Collectors.toMap(
                        Map.Entry::getKey,
                        entry -> filterRowsByModel(entry.getValue(), filter),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private Optional<BigDecimal> numericField(MetricResultRow row, String... keys) {
        return jsonField(row, keys).flatMap(this::toBigDecimal);
    }

    private Optional<Boolean> booleanField(MetricResultRow row, String... keys) {
        return jsonField(row, keys).flatMap(this::toBoolean);
    }

    private Optional<String> textField(MetricResultRow row, String... keys) {
        return jsonField(row, keys)
                .map(Object::toString)
                .map(String::trim)
                .filter(value -> !value.isBlank());
    }

    private Optional<Object> jsonField(MetricResultRow row, String... keys) {
        List<Map<String, Object>> maps = List.of(
                safeJsonMap(row.provenance()),
                safeJsonMap(row.inputPayload()),
                safeJsonMap(row.outputResult())
        );
        List<String> normalizedKeys = List.of(keys).stream().map(this::normalizeLookupKey).toList();
        return maps.stream()
                .map(map -> findJsonValue(map, normalizedKeys))
                .flatMap(Optional::stream)
                .findFirst();
    }

    @SuppressWarnings("unchecked")
    private Optional<Object> findJsonValue(Object value, List<String> normalizedKeys) {
        if (value instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null && normalizedKeys.contains(normalizeLookupKey(entry.getKey().toString()))) {
                    return Optional.ofNullable(entry.getValue());
                }
            }
            for (Object nested : map.values()) {
                Optional<Object> found = findJsonValue(nested, normalizedKeys);
                if (found.isPresent()) {
                    return found;
                }
            }
        } else if (value instanceof Iterable<?> iterable) {
            for (Object nested : iterable) {
                Optional<Object> found = findJsonValue(nested, normalizedKeys);
                if (found.isPresent()) {
                    return found;
                }
            }
        } else if (value != null && value.getClass().isArray()) {
            Object[] array = (Object[]) value;
            for (Object nested : array) {
                Optional<Object> found = findJsonValue(nested, normalizedKeys);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    private Optional<BigDecimal> toBigDecimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return Optional.of(decimal);
        }
        if (value instanceof Number number) {
            return Optional.of(BigDecimal.valueOf(number.doubleValue()));
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Optional.of(new BigDecimal(text.trim()));
            } catch (NumberFormatException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private Optional<Boolean> toBoolean(Object value) {
        if (value instanceof Boolean flag) {
            return Optional.of(flag);
        }
        if (value instanceof String text && !text.isBlank()) {
            return Optional.of(Boolean.parseBoolean(text.trim()));
        }
        return Optional.empty();
    }

    private String runInspectorPath(MetricResultRow row, String metricCode, String signalCode) {
        if (row.runId() == null) {
            return null;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("runId", row.runId().toString());
        if (row.modelVersionId() != null) {
            params.put("modelVersionId", row.modelVersionId().toString());
        }
        if (row.projectId() != null) {
            params.put("projectId", row.projectId().toString());
        }
        if (metricCode != null && !metricCode.isBlank()) {
            params.put("selectedMetricCode", metricCode);
        }
        if (signalCode != null && !signalCode.isBlank()) {
            params.put("selectedSignalCode", signalCode);
        }
        return "/agentops/run-inspector?" + params.entrySet().stream()
                .map(entry -> urlEncode(entry.getKey()) + "=" + urlEncode(entry.getValue()))
                .collect(Collectors.joining("&"));
    }

    private String recommendationKey(MetricRiskDashboardResponse.RecommendedActionDto action) {
        return normalizeCode(action.title()) + "|" + normalizeCode(action.segmentType()) + "|" + normalizeCode(action.segmentName());
    }

    private boolean isCriticalBucket(String bucketCode) {
        String normalized = normalizeCode(bucketCode);
        return normalized.contains("critical") && (normalized.contains("above") || normalized.contains("below"));
    }

    private BigDecimal anomalyImpact(MetricRiskDashboardResponse.MetricAnomalyDto anomaly) {
        BigDecimal actual = anomaly.actualValue();
        BigDecimal baseline = anomaly.baselineValue();
        if (actual == null || baseline == null) {
            return BigDecimal.ZERO;
        }
        return actual.subtract(baseline).abs();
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

    private OffsetDateTime calculationTimestamp(MetricResultRow row) {
        if (row == null) {
            return null;
        }
        if (row.calculatedAt() != null) {
            return row.calculatedAt();
        }
        return row.runStartedAt();
    }

    private String attemptNoun(int count) {
        int lastTwoDigits = Math.abs(count) % 100;
        if (lastTwoDigits >= 11 && lastTwoDigits <= 14) {
            return "попыток";
        }
        return switch (lastTwoDigits % 10) {
            case 1 -> "попытка";
            case 2, 3, 4 -> "попытки";
            default -> "попыток";
        };
    }

    private String scenarioPackageName(MetricResultRow row) {
        return defaultString(row.scenarioPackageName(), defaultString(row.scenarioPackageCode(), null));
    }

    private String breakdownKey(String value) {
        return defaultString(value, null);
    }

    private void putIfPresent(Map<String, Object> target, String key, String value) {
        String text = defaultString(value, null);
        if (text != null) {
            target.put(key, text);
        }
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String readableCode(String value) {
        String text = defaultString(value, null);
        if (text == null) {
            return null;
        }
        String[] parts = text.replace('-', '_').split("_+");
        List<String> words = new ArrayList<>();
        for (String part : parts) {
            if (!part.isBlank()) {
                words.add(part.substring(0, 1).toUpperCase(Locale.ROOT) + part.substring(1).toLowerCase(Locale.ROOT));
            }
        }
        return words.isEmpty() ? text : String.join(" ", words);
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

    private String displayMetricName(AgentOpsMetricDefinition metric) {
        if (metric == null) {
            return null;
        }
        if ("p95_latency_sec".equals(normalizeCode(metric.getCode()))) {
            return "p95-задержка ответа";
        }
        return metric.getName();
    }

    private String dataFreshness(List<MetricResultRow> rows, List<SourceSignalRow> signals) {
        Optional<OffsetDateTime> latestMetricTimestamp = (rows == null ? List.<MetricResultRow>of() : rows).stream()
                .map(this::timestamp)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
        Optional<OffsetDateTime> latestSignalTimestamp = (signals == null ? List.<SourceSignalRow>of() : signals).stream()
                .map(SourceSignalRow::lastSeenAt)
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
        Optional<OffsetDateTime> latestTimestamp = List.of(latestMetricTimestamp, latestSignalTimestamp).stream()
                .flatMap(Optional::stream)
                .max(Comparator.naturalOrder());
        if (latestTimestamp.isEmpty()) {
            return "нет данных";
        }
        Duration age = Duration.between(latestTimestamp.get().toInstant(), Instant.now());
        if (age.isNegative() || age.compareTo(Duration.ofMinutes(1)) < 0) {
            return "обновлено только что";
        }
        if (age.compareTo(Duration.ofHours(1)) < 0) {
            return "обновлено " + age.toMinutes() + " мин. назад";
        }
        if (age.compareTo(Duration.ofDays(1)) < 0) {
            return "обновлено " + age.toHours() + " ч назад";
        }
        return "обновлено " + age.toDays() + " дн. назад";
    }

    private String normalizedSegment(String value) {
        return normalizeCode(value).replaceAll("[^a-z0-9_]+", "_");
    }

    private String normalizeCode(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String normalizeLookupKey(String value) {
        return normalizeCode(value).replace("_", "");
    }

    private String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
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

    private Granularity resolveGranularity(String requested, Periods periods) {
        String normalized = normalizeCode(requested).replace("_", "");
        if ("5m".equals(normalized) || "5min".equals(normalized) || "5minute".equals(normalized) || "5minutes".equals(normalized)) {
            return new Granularity("5m", 5);
        }
        if ("15m".equals(normalized) || "15min".equals(normalized) || "15minute".equals(normalized) || "15minutes".equals(normalized)) {
            return new Granularity("15m", 15);
        }
        if ("1h".equals(normalized) || "hour".equals(normalized) || "1hour".equals(normalized)) {
            return new Granularity("1h", 60);
        }
        if ("1d".equals(normalized) || "day".equals(normalized) || "1day".equals(normalized) || "daily".equals(normalized)) {
            return new Granularity("1d", 1_440);
        }
        if ("1w".equals(normalized) || "week".equals(normalized) || "1week".equals(normalized) || "weekly".equals(normalized)) {
            return new Granularity("1w", 10_080);
        }
        Duration duration = Duration.between(periods.start(), periods.end());
        if (duration.compareTo(Duration.ofHours(48)) <= 0) {
            return new Granularity("5m", 5);
        }
        if (duration.compareTo(Duration.ofDays(7)) <= 0) {
            return new Granularity("1h", 60);
        }
        return new Granularity("1d", 1_440);
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private record Granularity(
            String code,
            int minutes
    ) {
    }

    private record Periods(
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd
    ) {
    }
}
