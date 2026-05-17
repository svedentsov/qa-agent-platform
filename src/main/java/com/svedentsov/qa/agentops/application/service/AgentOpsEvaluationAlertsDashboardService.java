package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentOpsEvaluationAlertsDashboardResponse;
import com.svedentsov.qa.agentops.application.config.AgentOpsAlertingProperties;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEvaluationAlertsReadRepository;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEvaluationAlertsReadRepository.AlertDashboardRow;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEvaluationAlertsReadRepository.EscalationStepRow;
import com.svedentsov.qa.agentops.domain.alerting.repository.AgentOpsEvaluationAlertsReadRepository.IncidentRow;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
public class AgentOpsEvaluationAlertsDashboardService {

    private static final int LOAD_LIMIT = 5_000;
    private static final int DEFAULT_PAGE_LIMIT = 25;
    private static final DateTimeFormatter BUCKET_LABEL_FORMATTER = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter INCIDENT_CODE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final List<String> DOMAIN_COLORS = List.of(
            "#2563eb", "#f59e0b", "#16a34a", "#dc2626", "#7c3aed", "#0891b2", "#94a3b8", "#ef4444"
    );

    private final AgentOpsEvaluationAlertsReadRepository readRepository;
    private final AgentOpsJsonService jsonService;
    private final AgentOpsAlertingProperties alertingProperties;

    public Mono<AgentOpsEvaluationAlertsDashboardResponse> getDashboard(
            UUID projectId,
            UUID modelVersionId,
            String period,
            OffsetDateTime periodStart,
            OffsetDateTime periodEnd,
            String severity,
            String domain,
            String agentName,
            String environment,
            String scenarioPackageCode,
            String escalationStage,
            String status,
            String responsible,
            int offset,
            int limit
    ) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        PeriodWindow window = resolveWindow(period, periodStart, periodEnd, now);
        Duration periodDuration = Duration.between(window.start(), window.end());
        OffsetDateTime previousStart = window.start().minus(periodDuration);
        OffsetDateTime previousEnd = window.start();

        Mono<List<AlertDashboardRow>> currentRows = readRepository.findAlertRows(
                        projectId,
                        modelVersionId,
                        severity,
                        domain,
                        agentName,
                        environment,
                        scenarioPackageCode,
                        escalationStage,
                        status,
                        responsible,
                        window.start(),
                        window.end(),
                        LOAD_LIMIT
                )
                .collectList();
        Mono<List<AlertDashboardRow>> previousRows = readRepository.findAlertRows(
                        projectId,
                        modelVersionId,
                        severity,
                        domain,
                        agentName,
                        environment,
                        scenarioPackageCode,
                        escalationStage,
                        status,
                        responsible,
                        previousStart,
                        previousEnd,
                        LOAD_LIMIT
                )
                .collectList();
        Mono<List<AlertDashboardRow>> acknowledgementRows = readRepository
                .findRecentAcknowledgements(projectId, modelVersionId, 8)
                .collectList();
        Mono<List<EscalationStepRow>> escalationSteps = readRepository
                .findEscalationSteps(projectId, modelVersionId)
                .collectList();
        Mono<List<IncidentRow>> incidentRows = readRepository
                .findRecentIncidents(projectId, modelVersionId, 8)
                .collectList();

        return Mono.zip(currentRows, previousRows, acknowledgementRows, escalationSteps, incidentRows)
                .map(tuple -> buildResponse(
                        tuple.getT1(),
                        tuple.getT2(),
                        tuple.getT3(),
                        tuple.getT4(),
                        tuple.getT5(),
                        window,
                        periodDuration,
                        now,
                        Math.max(offset, 0),
                        normalizeLimit(limit)
                ));
    }

    private AgentOpsEvaluationAlertsDashboardResponse buildResponse(
            List<AlertDashboardRow> currentRows,
            List<AlertDashboardRow> previousRows,
            List<AlertDashboardRow> acknowledgementRows,
            List<EscalationStepRow> escalationSteps,
            List<IncidentRow> incidentRows,
            PeriodWindow window,
            Duration periodDuration,
            OffsetDateTime now,
            int offset,
            int limit
    ) {
        List<AlertDashboardRow> openRows = currentRows.stream()
                .filter(this::isOpen)
                .sorted(alertComparator())
                .toList();
        List<AgentOpsEvaluationAlertsDashboardResponse.ActiveAlertDto> activeAlerts = openRows.stream()
                .skip(offset)
                .limit(limit)
                .map(row -> mapActiveAlert(row, now))
                .toList();

        return AgentOpsEvaluationAlertsDashboardResponse.builder()
                .generatedAt(now)
                .periodStart(window.start())
                .periodEnd(window.end())
                .periodLabel(humanPeriod(periodDuration))
                .live(true)
                .refreshIntervalSeconds(Math.max(1, alertingProperties.getDashboardRefreshIntervalSeconds()))
                .kpis(buildKpis(currentRows, previousRows, periodDuration))
                .activeAlerts(activeAlerts)
                .escalationRoute(buildEscalationRoute(escalationSteps, openRows))
                .recentIncidents(buildIncidents(incidentRows, now))
                .autoCloseRules(autoCloseRules())
                .deduplication(deduplicationPolicy())
                .trend(buildTrend(currentRows, window.start(), window.end()))
                .domainDistribution(buildDomainDistribution(currentRows))
                .recentAcknowledgements(buildAcknowledgements(acknowledgementRows, now))
                .operationalMetrics(buildOperationalMetrics(currentRows))
                .filters(buildFilters(currentRows))
                .pageMeta(AgentOpsEvaluationAlertsDashboardResponse.PageMetaDto.builder()
                        .offset(offset)
                        .limit(limit)
                        .total(openRows.size())
                        .hasMore(offset + limit < openRows.size())
                        .build())
                .build();
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.KpiDto> buildKpis(
            List<AlertDashboardRow> currentRows,
            List<AlertDashboardRow> previousRows,
            Duration periodDuration
    ) {
        String periodLabel = humanPeriod(periodDuration);
        return List.of(
                kpi("info", "Информационные", countBySeverity(currentRows, "info"), countBySeverity(previousRows, "info"), periodLabel, "info"),
                kpi("warning", "Предупреждения", countBySeverity(currentRows, "warning"), countBySeverity(previousRows, "warning"), periodLabel, "warning"),
                kpi("critical", "Критичные", countBySeverity(currentRows, "critical"), countBySeverity(previousRows, "critical"), periodLabel, "critical"),
                kpi("hardGate", "Нарушения жестких гейтов", count(currentRows, this::isHardGate), count(previousRows, this::isHardGate), periodLabel, "critical"),
                kpi("unconfirmed", "НЕ ПОДТВЕРЖДЕНЫ", count(currentRows, this::isUnconfirmed), count(previousRows, this::isUnconfirmed), periodLabel, "attention"),
                kpi("escalating", "В эскалации", count(currentRows, this::isEscalating), count(previousRows, this::isEscalating), periodLabel, "critical")
        );
    }

    private AgentOpsEvaluationAlertsDashboardResponse.KpiDto kpi(
            String key,
            String label,
            long current,
            long previous,
            String periodLabel,
            String tone
    ) {
        Double deltaPercent = deltaPercent(current, previous);
        String direction = current > previous ? "up" : current < previous ? "down" : "flat";
        String sign = deltaPercent == null || deltaPercent == 0 ? "" : deltaPercent > 0 ? "+" : "";
        String deltaLabel = deltaPercent == null
                ? "нет базы за " + periodLabel
                : sign + formatPercent(deltaPercent) + "% за " + periodLabel;
        return AgentOpsEvaluationAlertsDashboardResponse.KpiDto.builder()
                .key(key)
                .label(label)
                .value(current)
                .deltaPercent(deltaPercent)
                .deltaDirection(direction)
                .deltaLabel(deltaLabel)
                .tone(tone)
                .build();
    }

    private AgentOpsEvaluationAlertsDashboardResponse.ActiveAlertDto mapActiveAlert(AlertDashboardRow row, OffsetDateTime now) {
        Map<String, Object> details = jsonService.toMap(row.details());
        return AgentOpsEvaluationAlertsDashboardResponse.ActiveAlertDto.builder()
                .id(row.id())
                .alertType(row.alertType())
                .severity(normalize(row.severity(), "warning"))
                .scorecardId(row.scorecardId())
                .runId(row.runId())
                .sourceCode(row.sourceCode())
                .dedupeKey(row.dedupeKey())
                .metricCode(firstNonBlank(row.metricCode(), row.sourceCode(), row.metricName()))
                .metricName(firstNonBlank(row.metricName(), row.metricCode(), row.sourceCode()))
                .thresholdLabel(thresholdLabel(row))
                .observedValue(row.metricValue())
                .thresholdValue(row.thresholdValue())
                .domainCode(firstNonBlank(row.domainCode(), "general"))
                .domainName(firstNonBlank(row.domainName(), row.domainCode(), "Общий"))
                .agentName(firstNonBlank(row.agentName(), "Неизвестный агент"))
                .agentLevel(row.agentLevel())
                .environment(firstNonBlank(row.environment(), "prod"))
                .scenarioPackageCode(row.scenarioPackageCode())
                .scenarioPackageName(row.scenarioPackageName())
                .escalationStage(stage(row))
                .escalationStepTitle(row.escalationStepTitle())
                .responsible(responsible(row))
                .status(normalize(row.status(), "active"))
                .confirmationRequired(row.confirmationRequired())
                .hardGate(isHardGate(row))
                .slaRisk(slaRisk(row, now))
                .repeatCount(intDetail(details, "observedCount", 1))
                .ageSeconds(ageSeconds(row.triggeredAt(), now))
                .triggeredAt(row.triggeredAt())
                .nextEscalationAt(row.nextEscalationAt())
                .lastObservedAt(row.updatedAt())
                .inspectorPath(row.runId() == null ? null : "/agentops/run-inspector?runId=" + row.runId())
                .lineagePath(row.runId() == null ? null : "/agentops/run-lineage?runId=" + row.runId())
                .title(row.title())
                .message(row.message())
                .details(details)
                .build();
    }

    private AgentOpsEvaluationAlertsDashboardResponse.EscalationRouteDto buildEscalationRoute(
            List<EscalationStepRow> steps,
            List<AlertDashboardRow> openRows
    ) {
        UUID selectedChainId = steps.stream()
                .map(EscalationStepRow::chainId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
        List<EscalationStepRow> selectedSteps = selectedChainId == null
                ? List.of()
                : steps.stream()
                .filter(step -> selectedChainId.equals(step.chainId()))
                .filter(step -> step.stepId() != null)
                .sorted(Comparator.comparingInt(EscalationStepRow::sortOrder).thenComparingInt(EscalationStepRow::stepNumber))
                .toList();
        String chainName = selectedChainId == null
                ? "Маршрут эскалации не настроен"
                : steps.stream()
                .filter(step -> Objects.equals(step.chainId(), selectedChainId))
                .map(EscalationStepRow::chainName)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse("Текущий маршрут эскалации");

        Map<Integer, Long> queuedByStage = openRows.stream()
                .collect(Collectors.groupingBy(row -> stageNumber(row.escalationStepNumber()), LinkedHashMap::new, Collectors.counting()));
        int maxActiveStage = queuedByStage.keySet().stream().mapToInt(Integer::intValue).max().orElse(0);

        List<AgentOpsEvaluationAlertsDashboardResponse.EscalationRouteStepDto> routeSteps = selectedSteps.stream()
                .map(step -> AgentOpsEvaluationAlertsDashboardResponse.EscalationRouteStepDto.builder()
                        .level(step.stepNumber())
                        .stage("L" + step.stepNumber())
                        .title(step.title())
                        .targetType(step.targetType())
                        .target(step.target())
                        .waitMinutes(step.waitMinutes())
                        .queuedAlerts(queuedByStage.getOrDefault(step.stepNumber(), 0L))
                        .state(routeState(step.stepNumber(), queuedByStage, maxActiveStage))
                        .build())
                .toList();

        return AgentOpsEvaluationAlertsDashboardResponse.EscalationRouteDto.builder()
                .chainId(selectedChainId)
                .chainName(chainName)
                .steps(routeSteps)
                .build();
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.IncidentDto> buildIncidents(
            List<IncidentRow> incidentRows,
            OffsetDateTime now
    ) {
        return incidentRows.stream()
                .sorted(Comparator.comparing(IncidentRow::openedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(4)
                .map(row -> AgentOpsEvaluationAlertsDashboardResponse.IncidentDto.builder()
                        .code(incidentCode(row))
                        .alertId(row.alertId())
                        .severity(normalize(row.severity(), "critical"))
                        .status(normalize(row.status(), "open"))
                        .title(firstNonBlank(row.title(), "Инцидент"))
                        .summary(row.summary())
                        .agentName(row.agentName())
                        .ageSeconds(ageSeconds(row.openedAt(), now))
                        .openedAt(row.openedAt())
                        .build())
                .toList();
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.AcknowledgementDto> buildAcknowledgements(
            List<AlertDashboardRow> acknowledgementRows,
            OffsetDateTime now
    ) {
        return acknowledgementRows.stream()
                .filter(row -> row.acknowledgedAt() != null)
                .sorted(Comparator.comparing(AlertDashboardRow::acknowledgedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(5)
                .map(row -> AgentOpsEvaluationAlertsDashboardResponse.AcknowledgementDto.builder()
                        .alertId(row.id())
                        .actor(firstNonBlank(row.acknowledgedBy(), "system"))
                        .agentName(row.agentName())
                        .metricName(firstNonBlank(row.metricName(), row.metricCode(), row.sourceCode()))
                        .title(firstNonBlank(row.title(), row.message()))
                        .ageSeconds(ageSeconds(row.acknowledgedAt(), now))
                        .acknowledgedAt(row.acknowledgedAt())
                        .build())
                .toList();
    }

    private AgentOpsEvaluationAlertsDashboardResponse.OperationalMetricsDto buildOperationalMetrics(
            List<AlertDashboardRow> rows
    ) {
        long totalObservations = rows.stream()
                .mapToLong(row -> repeatCount(row, jsonService.toMap(row.details())))
                .sum();
        long repeatObservations = rows.stream()
                .mapToLong(row -> Math.max(0, repeatCount(row, jsonService.toMap(row.details())) - 1))
                .sum();
        long resolvedCount = rows.stream().filter(row -> row.resolvedAt() != null).count();
        long autoClosedCount = rows.stream().filter(this::isAutoClosed).count();

        return AgentOpsEvaluationAlertsDashboardResponse.OperationalMetricsDto.builder()
                .mttaSeconds(averageDurationSeconds(rows, AlertDashboardRow::acknowledgedAt))
                .mttrSeconds(averageDurationSeconds(rows, AlertDashboardRow::resolvedAt))
                .repeatRatePercent(ratioPercent(repeatObservations, Math.max(1, totalObservations)))
                .autoCloseRatioPercent(resolvedCount == 0 ? 0.0 : ratioPercent(autoClosedCount, resolvedCount))
                .totalObservations(totalObservations)
                .topNoisyAgents(topDimensions(
                        rows,
                        row -> firstNonBlank(row.agentName(), "unknown"),
                        row -> firstNonBlank(row.agentName(), "Unknown agent")
                ))
                .topNoisyDomains(topDimensions(
                        rows,
                        row -> firstNonBlank(row.domainCode(), "general"),
                        row -> firstNonBlank(row.domainName(), row.domainCode(), "General")
                ))
                .topNoisyMetrics(topDimensions(
                        rows,
                        row -> firstNonBlank(row.metricCode(), row.sourceCode(), "unknown"),
                        row -> firstNonBlank(row.metricName(), row.metricCode(), row.sourceCode(), "Metric")
                ))
                .build();
    }

    private Long averageDurationSeconds(
            List<AlertDashboardRow> rows,
            Function<AlertDashboardRow, OffsetDateTime> endExtractor
    ) {
        List<Long> durations = rows.stream()
                .filter(row -> row.triggeredAt() != null && endExtractor.apply(row) != null)
                .map(row -> Duration.between(row.triggeredAt(), endExtractor.apply(row)).toSeconds())
                .filter(seconds -> seconds >= 0)
                .toList();
        if (durations.isEmpty()) {
            return null;
        }
        long total = durations.stream().mapToLong(Long::longValue).sum();
        return Math.round(total / (double) durations.size());
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.TopDimensionDto> topDimensions(
            List<AlertDashboardRow> rows,
            Function<AlertDashboardRow, String> codeExtractor,
            Function<AlertDashboardRow, String> labelExtractor
    ) {
        Map<String, TopDimensionAccumulator> grouped = new LinkedHashMap<>();
        for (AlertDashboardRow row : rows) {
            Map<String, Object> details = jsonService.toMap(row.details());
            long weight = repeatCount(row, details);
            String code = firstNonBlank(codeExtractor.apply(row), "unknown");
            String label = firstNonBlank(labelExtractor.apply(row), code);
            grouped.computeIfAbsent(code, key -> new TopDimensionAccumulator(code, label)).add(weight);
        }
        long total = Math.max(1, grouped.values().stream().mapToLong(TopDimensionAccumulator::count).sum());
        return grouped.values().stream()
                .sorted(Comparator.comparingLong(TopDimensionAccumulator::count).reversed()
                        .thenComparing(TopDimensionAccumulator::label))
                .limit(5)
                .map(item -> AgentOpsEvaluationAlertsDashboardResponse.TopDimensionDto.builder()
                        .code(item.code())
                        .label(item.label())
                        .count(item.count())
                        .percent(Math.round(item.count() * 1000.0 / total) / 10.0)
                        .build())
                .toList();
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.TrendBucketDto> buildTrend(
            List<AlertDashboardRow> rows,
            OffsetDateTime start,
            OffsetDateTime end
    ) {
        long totalSeconds = Math.max(60, Duration.between(start, end).toSeconds());
        int bucketCount = (int) Math.min(30, Math.max(6, totalSeconds / 60));
        long bucketSeconds = Math.max(60, (long) Math.ceil(totalSeconds / (double) bucketCount));
        List<TrendAccumulator> buckets = IntStream.range(0, bucketCount)
                .mapToObj(index -> new TrendAccumulator(start.plusSeconds(index * bucketSeconds)))
                .collect(Collectors.toCollection(ArrayList::new));

        for (AlertDashboardRow row : rows) {
            OffsetDateTime triggeredAt = row.triggeredAt();
            if (triggeredAt == null || triggeredAt.isBefore(start) || triggeredAt.isAfter(end)) {
                continue;
            }
            int index = (int) Math.min(bucketCount - 1, Math.max(0, Duration.between(start, triggeredAt).toSeconds() / bucketSeconds));
            buckets.get(index).accept(row);
        }

        return buckets.stream()
                .map(bucket -> AgentOpsEvaluationAlertsDashboardResponse.TrendBucketDto.builder()
                        .bucketStart(bucket.bucketStart())
                        .label(bucket.bucketStart().format(BUCKET_LABEL_FORMATTER))
                        .info(bucket.info())
                        .warning(bucket.warning())
                        .critical(bucket.critical())
                        .hardGate(bucket.hardGate())
                        .total(bucket.total())
                        .build())
                .toList();
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.DomainDistributionDto> buildDomainDistribution(
            List<AlertDashboardRow> rows
    ) {
        Map<String, DomainAccumulator> grouped = new LinkedHashMap<>();
        for (AlertDashboardRow row : rows) {
            String code = firstNonBlank(row.domainCode(), "general");
            grouped.computeIfAbsent(code, key -> new DomainAccumulator(key, firstNonBlank(row.domainName(), key)))
                    .increment();
        }
        long total = Math.max(1, rows.size());
        List<DomainAccumulator> sorted = grouped.values().stream()
                .sorted(Comparator.comparingLong(DomainAccumulator::count).reversed().thenComparing(DomainAccumulator::domainName))
                .toList();
        return IntStream.range(0, sorted.size())
                .mapToObj(index -> {
                    DomainAccumulator domain = sorted.get(index);
                    return AgentOpsEvaluationAlertsDashboardResponse.DomainDistributionDto.builder()
                            .domainCode(domain.domainCode())
                            .domainName(domain.domainName())
                            .color(DOMAIN_COLORS.get(index % DOMAIN_COLORS.size()))
                            .count(domain.count())
                            .percent(Math.round(domain.count() * 1000.0 / total) / 10.0)
                            .build();
                })
                .toList();
    }

    private AgentOpsEvaluationAlertsDashboardResponse.FiltersDto buildFilters(List<AlertDashboardRow> rows) {
        return AgentOpsEvaluationAlertsDashboardResponse.FiltersDto.builder()
                .severities(facets(rows, row -> normalize(row.severity(), null), row -> normalize(row.severity(), null)))
                .statuses(facets(rows, row -> normalize(row.status(), null), row -> normalize(row.status(), null)))
                .domains(facets(rows, row -> firstNonBlank(row.domainCode(), "general"), row -> firstNonBlank(row.domainName(), row.domainCode(), "Общий")))
                .agents(facets(rows, AlertDashboardRow::agentName, AlertDashboardRow::agentName))
                .environments(facets(rows, row -> firstNonBlank(row.environment(), "prod"), row -> firstNonBlank(row.environment(), "prod")))
                .scenarioPackages(facets(rows, AlertDashboardRow::scenarioPackageCode, row -> firstNonBlank(row.scenarioPackageName(), row.scenarioPackageCode())))
                .escalationStages(facets(rows, this::stage, this::stage))
                .responsibles(facets(rows, this::responsible, this::responsible))
                .build();
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.FacetDto> facets(
            List<AlertDashboardRow> rows,
            Function<AlertDashboardRow, String> valueExtractor,
            Function<AlertDashboardRow, String> labelExtractor
    ) {
        Map<String, FacetAccumulator> grouped = new LinkedHashMap<>();
        for (AlertDashboardRow row : rows) {
            String value = blankToNull(valueExtractor.apply(row));
            if (value == null) {
                continue;
            }
            String label = firstNonBlank(labelExtractor.apply(row), value);
            grouped.computeIfAbsent(value, key -> new FacetAccumulator(key, label)).increment();
        }
        return grouped.values().stream()
                .sorted(Comparator.comparingLong(FacetAccumulator::count).reversed().thenComparing(FacetAccumulator::label))
                .map(facet -> AgentOpsEvaluationAlertsDashboardResponse.FacetDto.builder()
                        .value(facet.value())
                        .label(facet.label())
                        .count(facet.count())
                        .build())
                .toList();
    }

    private List<AgentOpsEvaluationAlertsDashboardResponse.AutoCloseRuleDto> autoCloseRules() {
        return List.of(
                AgentOpsEvaluationAlertsDashboardResponse.AutoCloseRuleDto.builder()
                        .code("metric_recovered_latest_scorecard")
                        .title("Метрика восстановилась")
                        .description("Закрывать, если свежая оценочная карта больше не генерирует тот же алерт")
                        .enabled(alertingProperties.isMetricRecoveredAutoCloseEnabled())
                        .build(),
                AgentOpsEvaluationAlertsDashboardResponse.AutoCloseRuleDto.builder()
                        .code("hard_gate_recovered_latest_scorecard")
                        .title("Оповещение не воспроизводится")
                        .description("Закрывать алерт жесткого гейта, если нарушение не повторилось в новой оценке")
                        .enabled(alertingProperties.isHardGateRecoveredAutoCloseEnabled())
                        .build(),
                AgentOpsEvaluationAlertsDashboardResponse.AutoCloseRuleDto.builder()
                        .code("stale_without_activity_24h")
                        .title("Нет активности больше суток")
                        .description("Закрывать, если возраст оповещения больше " + humanPeriod(alertingProperties.getStaleInactivityWindow()) + " и нет активности")
                        .enabled(alertingProperties.isStaleAutoCloseEnabled())
                        .build()
        );
    }

    private AgentOpsEvaluationAlertsDashboardResponse.DeduplicationPolicyDto deduplicationPolicy() {
        return AgentOpsEvaluationAlertsDashboardResponse.DeduplicationPolicyDto.builder()
                .keyPattern(alertingProperties.getDeduplicationDisplayKeyPattern())
                .window(humanPeriod(alertingProperties.getDeduplicationWindow()))
                .similarityThresholdPercent(alertingProperties.getDeduplicationSimilarityThresholdPercent())
                .action("Объединять в одно оповещение")
                .build();
    }

    private Comparator<AlertDashboardRow> alertComparator() {
        return Comparator
                .comparingInt((AlertDashboardRow row) -> severityRank(row.severity()))
                .thenComparing(AlertDashboardRow::triggeredAt, Comparator.nullsLast(Comparator.reverseOrder()));
    }

    private long countBySeverity(List<AlertDashboardRow> rows, String severity) {
        return rows.stream().filter(row -> severity.equals(normalize(row.severity(), ""))).count();
    }

    private long count(List<AlertDashboardRow> rows, Function<AlertDashboardRow, Boolean> predicate) {
        return rows.stream().filter(row -> Boolean.TRUE.equals(predicate.apply(row))).count();
    }

    private boolean isOpen(AlertDashboardRow row) {
        String status = normalize(row.status(), "");
        return "active".equals(status) || "acknowledged".equals(status);
    }

    private boolean isHardGate(AlertDashboardRow row) {
        String alertType = normalize(row.alertType(), "");
        return alertType.contains("hard-gate") || alertType.contains("hard_gate");
    }

    private boolean isUnconfirmed(AlertDashboardRow row) {
        return isOpen(row) && row.confirmationRequired() && row.acknowledgedAt() == null;
    }

    private boolean isEscalating(AlertDashboardRow row) {
        return isOpen(row)
                && !row.escalationCompleted()
                && (row.escalationStepNumber() > 0 || row.nextEscalationAt() != null || row.lastEscalatedAt() != null);
    }

    private boolean isAutoClosed(AlertDashboardRow row) {
        if (row.resolvedAt() == null) {
            return false;
        }
        String actor = normalize(row.resolvedBy(), "");
        String actionType = normalize(row.lastActionType(), "");
        return actor.contains("auto") || actionType.contains("auto-close") || actionType.contains("auto_close");
    }

    private String responsible(AlertDashboardRow row) {
        return firstNonBlank(row.assignedTo(), row.ownerTeam(), row.routingTarget(), "Не назначен");
    }

    private String stage(AlertDashboardRow row) {
        return "L" + stageNumber(row.escalationStepNumber());
    }

    private int stageNumber(int stepNumber) {
        return Math.max(stepNumber, 1);
    }

    private String thresholdLabel(AlertDashboardRow row) {
        if (blankToNull(row.thresholdLabel()) != null) {
            return row.thresholdLabel();
        }
        if (row.thresholdValue() != null) {
            return "порог " + row.thresholdValue();
        }
        return isHardGate(row) ? "жесткий гейт" : null;
    }

    private String slaRisk(AlertDashboardRow row, OffsetDateTime now) {
        OffsetDateTime startedAt = row.lastEscalatedAt() == null ? row.triggeredAt() : row.lastEscalatedAt();
        int slaMinutes = row.escalationDelayMinutes() <= 0 ? 30 : row.escalationDelayMinutes();
        if (startedAt == null) {
            return "normal";
        }
        long elapsedSeconds = Math.max(0, Duration.between(startedAt, now).toSeconds());
        long slaSeconds = Math.max(60, slaMinutes * 60L);
        if (elapsedSeconds >= slaSeconds) {
            return "breached";
        }
        return elapsedSeconds >= Math.round(slaSeconds * 0.7) ? "warning" : "normal";
    }

    private int repeatCount(AlertDashboardRow row, Map<String, Object> details) {
        int observedCount = intDetail(details, "observedCount", 1);
        if (observedCount > 1) {
            return observedCount;
        }
        return intDetail(details, "repeatCount", 1);
    }

    private int intDetail(Map<String, Object> details, String key, int fallback) {
        Object value = details.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private String incidentCode(AlertDashboardRow row) {
        String date = row.triggeredAt() == null
                ? OffsetDateTime.now(ZoneOffset.UTC).format(INCIDENT_CODE_DATE)
                : row.triggeredAt().format(INCIDENT_CODE_DATE);
        String suffix = row.id() == null ? "0000" : row.id().toString().replace("-", "").substring(0, 4).toUpperCase(Locale.ROOT);
        return "INC-" + date + "-" + suffix;
    }

    private String incidentCode(IncidentRow row) {
        String incidentKey = blankToNull(row.incidentKey());
        if (incidentKey != null) {
            return incidentKey;
        }
        String date = row.openedAt() == null
                ? OffsetDateTime.now(ZoneOffset.UTC).format(INCIDENT_CODE_DATE)
                : row.openedAt().format(INCIDENT_CODE_DATE);
        String suffix = row.alertId() == null ? "0000" : row.alertId().toString().replace("-", "").substring(0, 4).toUpperCase(Locale.ROOT);
        return "INC-" + date + "-" + suffix;
    }

    private String routeState(int level, Map<Integer, Long> queuedByStage, int maxActiveStage) {
        if (queuedByStage.getOrDefault(level, 0L) > 0) {
            return "active";
        }
        if (maxActiveStage == 0 && level == 1) {
            return "assigned";
        }
        return maxActiveStage > 0 && level < maxActiveStage ? "assigned" : "waiting";
    }

    private List<RouteStepSeed> fallbackRouteSteps() {
        return List.of(
                new RouteStepSeed(1, "Первая линия (поддержка агентов)", "team", "agent-support", 15),
                new RouteStepSeed(2, "Эксперт по домену", "team", "domain-experts", 30),
                new RouteStepSeed(3, "Руководитель направления", "team", "direction-leads", 60),
                new RouteStepSeed(4, "Операционный комитет", "committee", "ops-committee", 120)
        );
    }

    private PeriodWindow resolveWindow(String period, OffsetDateTime periodStart, OffsetDateTime periodEnd, OffsetDateTime now) {
        OffsetDateTime end = periodEnd == null ? now : periodEnd;
        OffsetDateTime start = periodStart == null ? end.minus(parsePeriod(period)) : periodStart;
        if (!start.isBefore(end)) {
            start = end.minusMinutes(15);
        }
        return new PeriodWindow(start, end);
    }

    private Duration parsePeriod(String period) {
        String normalized = blankToNull(period);
        if (normalized == null) {
            return Duration.ofMinutes(15);
        }
        String value = normalized.toLowerCase(Locale.ROOT);
        try {
            if (value.endsWith("m")) {
                return Duration.ofMinutes(Math.max(1, Long.parseLong(value.substring(0, value.length() - 1))));
            }
            if (value.endsWith("h")) {
                return Duration.ofHours(Math.max(1, Long.parseLong(value.substring(0, value.length() - 1))));
            }
            if (value.endsWith("d")) {
                return Duration.ofDays(Math.max(1, Long.parseLong(value.substring(0, value.length() - 1))));
            }
        } catch (NumberFormatException ignored) {
            return Duration.ofMinutes(15);
        }
        return Duration.ofMinutes(15);
    }

    private String humanPeriod(Duration duration) {
        long minutes = Math.max(1, duration.toMinutes());
        if (minutes < 60) {
            return minutes + "м";
        }
        if (minutes < 60 * 24 && minutes % 60 == 0) {
            return (minutes / 60) + "ч";
        }
        if (minutes % (60 * 24) == 0) {
            return (minutes / (60 * 24)) + "д";
        }
        return minutes + "м";
    }

    private long ageSeconds(OffsetDateTime point, OffsetDateTime now) {
        if (point == null) {
            return 0;
        }
        return Math.max(0, Duration.between(point, now).toSeconds());
    }

    private Double deltaPercent(long current, long previous) {
        if (previous == 0) {
            return current == 0 ? 0.0 : null;
        }
        double value = ((current - previous) * 100.0) / previous;
        return Math.round(value * 10.0) / 10.0;
    }

    private String formatPercent(Double value) {
        if (value == null) {
            return "";
        }
        if (Math.rint(value) == value) {
            return String.valueOf(value.longValue());
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }

    private Double ratioPercent(long numerator, long denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return Math.round(numerator * 1000.0 / denominator) / 10.0;
    }

    private int severityRank(String severity) {
        return switch (normalize(severity, "")) {
            case "critical" -> 0;
            case "warning" -> 1;
            case "info" -> 2;
            default -> 3;
        };
    }

    private int normalizeLimit(int limit) {
        if (limit <= 0) {
            return DEFAULT_PAGE_LIMIT;
        }
        return Math.min(limit, 100);
    }

    private String normalize(String value, String fallback) {
        String normalized = blankToNull(value);
        if (normalized == null) {
            return fallback;
        }
        return normalized.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private record PeriodWindow(OffsetDateTime start, OffsetDateTime end) {
    }

    private record RouteStepSeed(int level, String title, String targetType, String target, int waitMinutes) {
    }

    private static final class TrendAccumulator {
        private final OffsetDateTime bucketStart;
        private long info;
        private long warning;
        private long critical;
        private long hardGate;

        private TrendAccumulator(OffsetDateTime bucketStart) {
            this.bucketStart = bucketStart;
        }

        private void accept(AlertDashboardRow row) {
            String severity = row.severity() == null ? "" : row.severity().toLowerCase(Locale.ROOT);
            if ("critical".equals(severity)) {
                critical++;
            } else if ("warning".equals(severity)) {
                warning++;
            } else {
                info++;
            }
            String alertType = row.alertType() == null ? "" : row.alertType().toLowerCase(Locale.ROOT);
            if (alertType.contains("hard_gate") || alertType.contains("hard-gate")) {
                hardGate++;
            }
        }

        private OffsetDateTime bucketStart() {
            return bucketStart;
        }

        private long info() {
            return info;
        }

        private long warning() {
            return warning;
        }

        private long critical() {
            return critical;
        }

        private long hardGate() {
            return hardGate;
        }

        private long total() {
            return info + warning + critical;
        }
    }

    private static final class DomainAccumulator {
        private final String domainCode;
        private final String domainName;
        private long count;

        private DomainAccumulator(String domainCode, String domainName) {
            this.domainCode = domainCode;
            this.domainName = domainName;
        }

        private void increment() {
            count++;
        }

        private String domainCode() {
            return domainCode;
        }

        private String domainName() {
            return domainName;
        }

        private long count() {
            return count;
        }
    }

    private static final class FacetAccumulator {
        private final String value;
        private final String label;
        private long count;

        private FacetAccumulator(String value, String label) {
            this.value = value;
            this.label = label;
        }

        private void increment() {
            count++;
        }

        private String value() {
            return value;
        }

        private String label() {
            return label;
        }

        private long count() {
            return count;
        }
    }

    private static final class TopDimensionAccumulator {
        private final String code;
        private final String label;
        private long count;

        private TopDimensionAccumulator(String code, String label) {
            this.code = code;
            this.label = label;
        }

        private void add(long value) {
            count += Math.max(1, value);
        }

        private String code() {
            return code;
        }

        private String label() {
            return label;
        }

        private long count() {
            return count;
        }
    }
}
