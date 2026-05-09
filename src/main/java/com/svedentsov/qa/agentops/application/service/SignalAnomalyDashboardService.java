package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.SignalAnomalyDashboardResponse;
import com.svedentsov.qa.agentops.application.query.SignalAnomalyDashboardQuery;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalAnomalyReadRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.SignalAnomalyReadRepository.SignalValueRow;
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
import java.util.ArrayList;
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
public class SignalAnomalyDashboardService {

    private static final int LOAD_LIMIT = 20_000;
    private static final int DEFAULT_TABLE_LIMIT = 50;
    private static final int DEFAULT_RELATED_RUN_LIMIT = 10;
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final SignalAnomalyReadRepository readRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final SignalMetricAliasService aliasService;
    private final SignalAnomalyDetectionService detectionService;
    private final AgentOpsJsonService jsonService;

    public Mono<SignalAnomalyDashboardResponse> getDashboard(SignalAnomalyDashboardQuery query) {
        Periods periods = resolvePeriods(query);
        String normalizedSignal = blankToNull(normalize(query.signalCode()));
        Mono<List<SignalValueRow>> currentRowsMono = readRepository.findSignalValues(
                query.projectId(),
                query.modelVersionId(),
                query.agentName(),
                query.agentLevel(),
                query.environment(),
                normalizedSignal,
                toOffset(periods.start()),
                toOffset(periods.end()),
                LOAD_LIMIT
        ).collectList();
        Mono<List<SignalValueRow>> baselineRowsMono = readRepository.findSignalValues(
                query.projectId(),
                query.modelVersionId(),
                query.agentName(),
                query.agentLevel(),
                query.environment(),
                normalizedSignal,
                toOffset(periods.compareStart()),
                toOffset(periods.compareEnd()),
                LOAD_LIMIT
        ).collectList();
        Mono<Map<String, AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                .collectMap(metric -> normalize(metric.getCode()), Function.identity(), LinkedHashMap::new);
        Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = metricGroupRepository.findAllByOrderBySortOrderAsc()
                .collectMap(AgentOpsMetricGroup::getId, Function.identity(), LinkedHashMap::new);

        return Mono.zip(currentRowsMono, baselineRowsMono, metricsMono, groupsMono)
                .map(data -> buildDashboard(
                        query,
                        periods,
                        data.getT1(),
                        data.getT2(),
                        data.getT3(),
                        data.getT4()
                ));
    }

    public Mono<SignalAnomalyDashboardResponse.SelectedSignalDto> getSignalDetails(SignalAnomalyDashboardQuery query) {
        return getDashboard(query).map(SignalAnomalyDashboardResponse::selectedSignal);
    }

    public Mono<List<SignalAnomalyDashboardResponse.RelatedRunDto>> getRelatedRuns(SignalAnomalyDashboardQuery query) {
        if (query.signalCode() == null || query.signalCode().isBlank()) {
            return Mono.error(new IllegalArgumentException("Код сигнала обязателен"));
        }
        Periods periods = resolvePeriods(query);
        OffsetDateTime start = query.anomalyStart() == null ? toOffset(periods.start()) : toOffset(query.anomalyStart());
        OffsetDateTime end = query.anomalyEnd() == null ? toOffset(periods.end()) : toOffset(query.anomalyEnd());
        Mono<List<SignalValueRow>> rowsMono = readRepository.findSignalValues(
                query.projectId(),
                query.modelVersionId(),
                query.agentName(),
                query.agentLevel(),
                query.environment(),
                normalize(query.signalCode()),
                start,
                end,
                relatedRunLimit(query)
        ).collectList();
        Mono<Map<String, AgentOpsMetricDefinition>> metricsMono = metricDefinitionRepository.findByActiveTrueOrderByCodeAsc()
                .collectMap(metric -> normalize(metric.getCode()), Function.identity(), LinkedHashMap::new);
        return Mono.zip(rowsMono, metricsMono)
                .map(data -> {
                    SignalMetricAliasService.SignalProfile profile = profile(query.signalCode(), data.getT1(), data.getT2());
                    return relatedRuns(data.getT1(), profile, relatedRunLimit(query), start, end);
                });
    }

    private SignalAnomalyDashboardResponse buildDashboard(
            SignalAnomalyDashboardQuery query,
            Periods periods,
            List<SignalValueRow> currentRows,
            List<SignalValueRow> baselineRows,
            Map<String, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        Map<String, List<SignalValueRow>> currentBySignal = groupBySignal(currentRows);
        Map<String, List<SignalValueRow>> baselineBySignal = groupBySignal(baselineRows);
        LinkedHashSet<String> signalCodes = new LinkedHashSet<>(currentBySignal.keySet());
        signalCodes.addAll(baselineBySignal.keySet());
        if (query.signalCode() != null && !query.signalCode().isBlank()) {
            signalCodes.add(normalize(query.signalCode()));
        }

        List<SignalBundle> bundles = signalCodes.stream()
                .map(code -> buildBundle(code, currentBySignal.getOrDefault(code, List.of()), baselineBySignal.getOrDefault(code, List.of()), metrics))
                .sorted(Comparator
                        .comparingInt((SignalBundle bundle) -> severityRank(bundle.detection().severity())).reversed()
                        .thenComparing(bundle -> bundle.profile().signalCode()))
                .toList();
        List<SignalAnomalyDashboardResponse.SignalCardDto> cards = bundles.stream()
                .map(this::signalCard)
                .toList();
        List<SignalAnomalyDashboardResponse.SignalAnomalyRowDto> allAnomalies = bundles.stream()
                .flatMap(bundle -> anomalyRows(bundle, metrics, groups).stream())
                .sorted(Comparator
                        .comparingInt((SignalAnomalyDashboardResponse.SignalAnomalyRowDto row) -> severityRank(row.severity())).reversed()
                        .thenComparing(SignalAnomalyDashboardResponse.SignalAnomalyRowDto::firstDetected, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        List<SignalAnomalyDashboardResponse.SignalAnomalyRowDto> filteredAnomalies = allAnomalies.stream()
                .filter(row -> matches(query.severity(), row.severity()))
                .filter(row -> matches(query.status(), row.status()))
                .limit(tableLimit(query))
                .toList();
        SignalBundle selectedBundle = selectedBundle(query, bundles, filteredAnomalies).orElse(null);
        SignalAnomalyDashboardResponse.SelectedSignalDto selectedSignal = selectedBundle == null
                ? null
                : selectedSignal(selectedBundle, query, periods, metrics, groups);
        SignalAnomalyDashboardResponse.SignalAnomalySummaryDto summary = summary(bundles, currentRows);
        return SignalAnomalyDashboardResponse.builder()
                .headerMeta(SignalAnomalyDashboardResponse.HeaderMetaDto.builder()
                        .generatedAt(Instant.now())
                        .projectId(query.projectId())
                        .modelVersionId(query.modelVersionId())
                        .periodStart(periods.start())
                        .periodEnd(periods.end())
                        .compareStart(periods.compareStart())
                        .compareEnd(periods.compareEnd())
                        .selectedSignalCode(selectedBundle == null ? normalize(query.signalCode()) : selectedBundle.profile().signalCode())
                        .dataFreshness(dataFreshness(currentRows, baselineRows))
                        .build())
                .summary(summary)
                .kpis(kpis(summary, bundles, currentRows))
                .signals(cards)
                .anomalies(filteredAnomalies)
                .selectedSignal(selectedSignal)
                .filters(filters(currentRows, allAnomalies))
                .dataQuality(dataQuality(currentRows, baselineRows, bundles))
                .pageMeta(SignalAnomalyDashboardResponse.PageMetaDto.builder()
                        .limit(tableLimit(query))
                        .returnedAnomalies(filteredAnomalies.size())
                        .totalAnomalies(allAnomalies.size())
                        .relatedRunLimit(relatedRunLimit(query))
                        .build())
                .build();
    }

    private SignalBundle buildBundle(
            String signalCode,
            List<SignalValueRow> currentRows,
            List<SignalValueRow> baselineRows,
            Map<String, AgentOpsMetricDefinition> metrics
    ) {
        List<String> metricCodes = metricCodes(currentRows, baselineRows);
        String displayName = firstNonBlank(
                currentRows.stream().map(SignalValueRow::signalDisplayName).filter(Objects::nonNull).findFirst().orElse(null),
                baselineRows.stream().map(SignalValueRow::signalDisplayName).filter(Objects::nonNull).findFirst().orElse(null),
                signalCode
        );
        String unit = firstNonBlank(
                currentRows.stream().map(SignalValueRow::unit).filter(Objects::nonNull).findFirst().orElse(null),
                baselineRows.stream().map(SignalValueRow::unit).filter(Objects::nonNull).findFirst().orElse(null)
        );
        SignalMetricAliasService.SignalProfile profile = aliasService.resolve(signalCode, displayName, unit, metricCodes, metrics);
        SignalAnomalyDetectionService.SignalDetectionResult detection = detectionService.detect(
                profile.signalCode(),
                profile.displayName(),
                profile.unit(),
                profile.direction(),
                samples(currentRows),
                samples(baselineRows)
        );
        return new SignalBundle(profile, detection, currentRows, baselineRows);
    }

    private SignalMetricAliasService.SignalProfile profile(
            String signalCode,
            List<SignalValueRow> rows,
            Map<String, AgentOpsMetricDefinition> metrics
    ) {
        String normalized = normalize(signalCode);
        String displayName = rows.stream().map(SignalValueRow::signalDisplayName).filter(Objects::nonNull).findFirst().orElse(normalized);
        String unit = rows.stream().map(SignalValueRow::unit).filter(Objects::nonNull).findFirst().orElse(null);
        return aliasService.resolve(normalized, displayName, unit, metricCodes(rows, List.of()), metrics);
    }

    private List<SignalAnomalyDetectionService.SignalSample> samples(List<SignalValueRow> rows) {
        return rows.stream()
                .filter(row -> row.numericValue() != null)
                .map(row -> new SignalAnomalyDetectionService.SignalSample(
                        firstNonNull(row.observedAt(), row.runStartedAt()),
                        row.numericValue(),
                        row.runId()
                ))
                .filter(sample -> sample.timestamp() != null)
                .toList();
    }

    private SignalAnomalyDashboardResponse.SignalCardDto signalCard(SignalBundle bundle) {
        SignalAnomalyDetectionService.SignalDetectionResult detection = bundle.detection();
        return SignalAnomalyDashboardResponse.SignalCardDto.builder()
                .signalCode(bundle.profile().signalCode())
                .displayName(bundle.profile().displayName())
                .unit(bundle.profile().unit())
                .direction(bundle.profile().direction())
                .currentValue(scale(detection.currentValue()))
                .formattedCurrentValue(formatValue(detection.currentValue(), bundle.profile().unit()))
                .baselineValue(scale(detection.baselineValue()))
                .formattedBaselineValue(formatValue(detection.baselineValue(), bundle.profile().unit()))
                .expectedMin(scale(detection.expectedMin()))
                .expectedMax(scale(detection.expectedMax()))
                .formattedExpectedRange(expectedRange(detection.expectedMin(), detection.expectedMax(), bundle.profile().unit()))
                .zScore(scale(detection.zScore()))
                .driftScore(scale(detection.driftScore()))
                .severity(detection.severity())
                .status(detection.status())
                .sampleCount(detection.sampleCount())
                .affectedMetricCodes(bundle.profile().affectedMetricCodes())
                .series(detection.points().stream()
                        .map(point -> SignalAnomalyDashboardResponse.SeriesPointDto.builder()
                                .timestamp(point.timestamp())
                                .observedValue(scale(point.value()))
                                .formattedObservedValue(formatValue(point.value(), bundle.profile().unit()))
                                .expectedMin(scale(point.expectedMin()))
                                .expectedMax(scale(point.expectedMax()))
                                .anomalous(point.anomalous())
                                .severity(point.severity())
                                .runId(point.runId())
                                .build())
                        .toList())
                .anomalyWindows(detection.windows().stream()
                        .map(window -> SignalAnomalyDashboardResponse.AnomalyWindowDto.builder()
                                .startedAt(window.startedAt())
                                .endedAt(window.endedAt())
                                .peakValue(scale(window.peakValue()))
                                .formattedPeakValue(formatValue(window.peakValue(), bundle.profile().unit()))
                                .zScore(scale(window.zScore()))
                                .severity(window.severity())
                                .status(window.status())
                                .sampleCount(window.sampleCount())
                                .build())
                        .toList())
                .build();
    }

    private List<SignalAnomalyDashboardResponse.SignalAnomalyRowDto> anomalyRows(
            SignalBundle bundle,
            Map<String, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        List<SignalAnomalyDetectionService.AnomalyWindow> windows = bundle.detection().windows();
        if (windows.isEmpty() && !"none".equals(bundle.detection().severity())
                && !"insufficient_data".equals(bundle.detection().status())) {
            windows = List.of(new SignalAnomalyDetectionService.AnomalyWindow(
                    latestTimestamp(bundle.currentRows()),
                    latestTimestamp(bundle.currentRows()),
                    bundle.detection().currentValue(),
                    bundle.detection().zScore(),
                    bundle.detection().severity(),
                    bundle.detection().status(),
                    1
            ));
        }
        return windows.stream()
                .filter(window -> !"none".equals(window.severity()))
                .map(window -> anomalyRow(bundle, window, metrics, groups))
                .toList();
    }

    private SignalAnomalyDashboardResponse.SignalAnomalyRowDto anomalyRow(
            SignalBundle bundle,
            SignalAnomalyDetectionService.AnomalyWindow window,
            Map<String, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        List<SignalValueRow> relatedRows = rowsInWindow(bundle.currentRows(), window.startedAt(), window.endedAt());
        LinkedHashSet<String> agents = relatedRows.stream()
                .map(SignalValueRow::agentName)
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.toCollection(LinkedHashSet::new));
        return SignalAnomalyDashboardResponse.SignalAnomalyRowDto.builder()
                .anomalyId(bundle.profile().signalCode() + "_" + timestampKey(window.startedAt()))
                .signalCode(bundle.profile().signalCode())
                .signalName(bundle.profile().displayName())
                .observedValue(scale(window.peakValue()))
                .formattedObservedValue(formatValue(window.peakValue(), bundle.profile().unit()))
                .expectedRange(expectedRange(bundle.detection().expectedMin(), bundle.detection().expectedMax(), bundle.profile().unit()))
                .expectedMin(scale(bundle.detection().expectedMin()))
                .expectedMax(scale(bundle.detection().expectedMax()))
                .zScore(scale(window.zScore()))
                .driftScore(scale(bundle.detection().driftScore()))
                .affectedMetrics(affectedMetrics(bundle.profile().affectedMetricCodes(), metrics, groups, window.severity()))
                .affectedAgents(new ArrayList<>(agents))
                .severity(window.severity())
                .status(window.status())
                .firstDetected(window.startedAt())
                .lastDetected(window.endedAt())
                .linkedRunCount(relatedRows.stream().map(SignalValueRow::runId).filter(Objects::nonNull).distinct().count())
                .drillDownParams(drillDownParams(bundle.profile().signalCode(), window.startedAt(), window.endedAt()))
                .build();
    }

    private SignalAnomalyDashboardResponse.SelectedSignalDto selectedSignal(
            SignalBundle bundle,
            SignalAnomalyDashboardQuery query,
            Periods periods,
            Map<String, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        SignalAnomalyDetectionService.AnomalyWindow window = bundle.detection().windows().stream()
                .filter(candidate -> "active".equals(candidate.status()))
                .findFirst()
                .or(() -> bundle.detection().windows().stream().findFirst())
                .orElse(null);
        OffsetDateTime relatedStart = query.anomalyStart() == null
                ? (window == null ? toOffset(periods.start()) : window.startedAt())
                : toOffset(query.anomalyStart());
        OffsetDateTime relatedEnd = query.anomalyEnd() == null
                ? (window == null ? toOffset(periods.end()) : window.endedAt())
                : toOffset(query.anomalyEnd());
        return SignalAnomalyDashboardResponse.SelectedSignalDto.builder()
                .signalCode(bundle.profile().signalCode())
                .displayName(bundle.profile().displayName())
                .overview(overview(bundle))
                .possibleCauses(possibleCauses(bundle, metrics, groups))
                .relatedRuns(relatedRuns(bundle.currentRows(), bundle.profile(), relatedRunLimit(query), relatedStart, relatedEnd))
                .recommendedActions(recommendedActions(bundle, metrics, groups))
                .confidenceRecommendation(confidenceRecommendation(bundle, metrics))
                .detectionMetadata(SignalAnomalyDashboardResponse.SignalAnomalyDetectionMetadataDto.builder()
                        .detectionModel("rolling_zscore_ewma")
                        .minimumSampleCount(bundle.detection().config().minimumSampleCount())
                        .zScoreWarningThreshold(bd(bundle.detection().config().zScoreWarningThreshold()))
                        .zScoreCriticalThreshold(bd(bundle.detection().config().zScoreCriticalThreshold()))
                        .ewmaAlpha(bd(bundle.detection().config().ewmaAlpha()))
                        .baselineStart(toOffset(periods.compareStart()))
                        .baselineEnd(toOffset(periods.compareEnd()))
                        .baselineSampleCount(bundle.detection().baselineSampleCount())
                        .dataStatus(bundle.detection().dataStatus())
                        .build())
                .build();
    }

    private SignalAnomalyDashboardResponse.SignalAnomalySummaryDto summary(
            List<SignalBundle> bundles,
            List<SignalValueRow> currentRows
    ) {
        long active = bundles.stream().filter(bundle -> "active".equals(bundle.detection().status())).count();
        long critical = bundles.stream().filter(bundle -> "critical".equals(bundle.detection().severity())).count();
        long drift = bundles.stream()
                .filter(bundle -> bundle.detection().driftScore() != null && bundle.detection().driftScore().abs().compareTo(new BigDecimal("1.500000")) >= 0)
                .count();
        long broken = currentRows.stream().filter(row -> isBrokenQuality(row.qualityStatus())).count();
        BigDecimal confidenceLoss = confidenceLoss(active, critical, drift, broken);
        String status = critical > 0 ? "critical" : active > 0 ? "warning" : drift > 0 ? "watching" : "normal";
        List<String> reasons = new ArrayList<>();
        if (active > 0) {
            reasons.add("Есть активные аномалии сигналов.");
        }
        if (critical > 0) {
            reasons.add("Обнаружены критические всплески.");
        }
        if (broken > 0) {
            reasons.add("Есть сигналы с проблемным статусом качества.");
        }
        if (reasons.isEmpty()) {
            reasons.add("Активных аномалий за период не найдено.");
        }
        return SignalAnomalyDashboardResponse.SignalAnomalySummaryDto.builder()
                .activeAnomalies(active)
                .criticalSpikes(critical)
                .driftingSignals(drift)
                .brokenSources(broken)
                .confidenceLossPercent(confidenceLoss)
                .status(status)
                .statusReasons(reasons)
                .build();
    }

    private List<SignalAnomalyDashboardResponse.SignalAnomalyKpiDto> kpis(
            SignalAnomalyDashboardResponse.SignalAnomalySummaryDto summary,
            List<SignalBundle> bundles,
            List<SignalValueRow> currentRows
    ) {
        return List.of(
                kpi("active_anomalies", "Активные аномалии", BigDecimal.valueOf(summary.activeAnomalies()), null, summary.status(), "Сигналы с активным аномальным окном."),
                kpi("critical_spikes", "Критические всплески", BigDecimal.valueOf(summary.criticalSpikes()), null, summary.criticalSpikes() > 0 ? "critical" : "normal", "Сигналы выше критического статистического порога."),
                kpi("signal_drift", "Дрейф сигналов", BigDecimal.valueOf(summary.driftingSignals()), null, summary.driftingSignals() > 0 ? "watching" : "normal", "Сигналы с устойчивым дрейфом по EWMA."),
                kpi("broken_sources", "Сломанные источники", BigDecimal.valueOf(summary.brokenSources()), null, summary.brokenSources() > 0 ? "warning" : "normal", "Сигналы выполнения с проблемным статусом качества."),
                kpi("confidence_loss", "Потеря уверенности", summary.confidenceLossPercent(), "%", summary.confidenceLossPercent().compareTo(BigDecimal.ZERO) > 0 ? "warning" : "normal", "Расчетное снижение уверенности итогового балла.")
        );
    }

    private SignalAnomalyDashboardResponse.SignalAnomalyKpiDto kpi(
            String code,
            String title,
            BigDecimal value,
            String unit,
            String status,
            String description
    ) {
        return SignalAnomalyDashboardResponse.SignalAnomalyKpiDto.builder()
                .code(code)
                .title(title)
                .value(scale(value))
                .formattedValue("%".equals(unit) ? formatPercentNumber(value) : formatPlain(value))
                .delta(null)
                .formattedDelta(null)
                .trend("flat")
                .status(status)
                .description(description)
                .build();
    }

    private SignalAnomalyDashboardResponse.SignalAnomalyFiltersDto filters(
            List<SignalValueRow> currentRows,
            List<SignalAnomalyDashboardResponse.SignalAnomalyRowDto> anomalies
    ) {
        return SignalAnomalyDashboardResponse.SignalAnomalyFiltersDto.builder()
                .signalCodes(currentRows.stream().map(row -> normalize(row.signalCode())).filter(value -> !value.isBlank()).distinct().sorted().toList())
                .severities(anomalies.stream().map(SignalAnomalyDashboardResponse.SignalAnomalyRowDto::severity).filter(Objects::nonNull).distinct().sorted().toList())
                .statuses(anomalies.stream().map(SignalAnomalyDashboardResponse.SignalAnomalyRowDto::status).filter(Objects::nonNull).distinct().sorted().toList())
                .agentNames(currentRows.stream().map(SignalValueRow::agentName).filter(value -> value != null && !value.isBlank()).distinct().sorted().toList())
                .metricCodes(anomalies.stream()
                        .flatMap(row -> row.affectedMetrics().stream())
                        .map(SignalAnomalyDashboardResponse.AffectedMetricDto::metricCode)
                        .filter(Objects::nonNull)
                        .distinct()
                        .sorted()
                        .toList())
                .environments(currentRows.stream().map(SignalValueRow::environment).filter(value -> value != null && !value.isBlank()).distinct().sorted().toList())
                .build();
    }

    private SignalAnomalyDashboardResponse.DataQualityDto dataQuality(
            List<SignalValueRow> currentRows,
            List<SignalValueRow> baselineRows,
            List<SignalBundle> bundles
    ) {
        int insufficient = (int) bundles.stream()
                .filter(bundle -> "insufficient_data".equals(bundle.detection().dataStatus()))
                .count();
        List<String> notes = new ArrayList<>();
        if (currentRows.isEmpty()) {
            notes.add("Нет сигналов выполнения за выбранный период.");
        }
        if (baselineRows.isEmpty()) {
            notes.add("Нет периода базовой линии, статистический диапазон будет частичным.");
        }
        if (insufficient > 0) {
            notes.add("Для части сигналов недостаточно точек для z-оценки.");
        }
        String status = currentRows.isEmpty() ? "no_data" : insufficient > 0 || baselineRows.isEmpty() ? "partial_data" : "ok";
        return SignalAnomalyDashboardResponse.DataQualityDto.builder()
                .status(status)
                .totalSamples((long) currentRows.size() + baselineRows.size())
                .currentSamples(currentRows.size())
                .baselineSamples(baselineRows.size())
                .insufficientDataSignalCount(insufficient)
                .notes(notes)
                .build();
    }

    private List<SignalAnomalyDashboardResponse.AffectedMetricDto> affectedMetrics(
            List<String> metricCodes,
            Map<String, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups,
            String severity
    ) {
        return safeList(metricCodes).stream()
                .map(this::normalize)
                .filter(code -> !code.isBlank())
                .distinct()
                .map(code -> {
                    AgentOpsMetricDefinition metric = metrics.get(code);
                    AgentOpsMetricGroup group = metric == null ? null : groups.get(metric.getGroupId());
                    return SignalAnomalyDashboardResponse.AffectedMetricDto.builder()
                            .metricCode(code)
                            .metricName(metric == null ? code : metric.getName())
                            .groupCode(group == null ? null : group.getCode())
                            .direction(metric == null ? null : metric.getDirection())
                            .impactLevel(impactLevel(severity))
                            .build();
                })
                .toList();
    }

    private String overview(SignalBundle bundle) {
        String value = formatValue(bundle.detection().currentValue(), bundle.profile().unit());
        String expected = expectedRange(bundle.detection().expectedMin(), bundle.detection().expectedMax(), bundle.profile().unit());
        if ("insufficient_data".equals(bundle.detection().status())) {
            return "Для сигнала " + bundle.profile().signalCode() + " пока недостаточно точек, чтобы надежно построить ожидаемый диапазон.";
        }
        return "Сигнал " + bundle.profile().signalCode() + " сейчас равен " + value
                + ", ожидаемый диапазон " + expected + ", z-оценка "
                + formatPlain(bundle.detection().zScore()) + ".";
    }

    private List<SignalAnomalyDashboardResponse.PossibleCauseDto> possibleCauses(
            SignalBundle bundle,
            Map<String, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        List<SignalAnomalyDashboardResponse.PossibleCauseDto> causes = new ArrayList<>();
        long brokenQuality = bundle.currentRows().stream().filter(row -> isBrokenQuality(row.qualityStatus())).count();
        long totalRows = bundle.currentRows().size();
        if (brokenQuality > 0) {
            causes.add(cause(
                    "signal_quality_status",
                    "Проблема качества сигнала",
                    "Часть наблюдений сигнала пришла с проблемным статусом качества.",
                    bundle,
                    ratio(brokenQuality, totalRows),
                    "проблемныхТочек=" + brokenQuality + ", всегоТочек=" + totalRows
            ));
        }
        if ("insufficient_data".equals(bundle.detection().dataStatus())) {
            causes.add(cause(
                    "insufficient_signal_history",
                    "Недостаточно истории сигнала",
                    "Для сигнала не хватает наблюдений, чтобы надежно отделить обычный шум от регрессии.",
                    bundle,
                    new BigDecimal("0.80"),
                    "текущихТочек=" + bundle.detection().sampleCount()
                            + ", точекБазовойЛинии=" + bundle.detection().baselineSampleCount()
            ));
        }
        if (bundle.detection().driftScore() != null && bundle.detection().driftScore().abs().compareTo(new BigDecimal("1.500000")) >= 0) {
            causes.add(cause(
                    "baseline_distribution_drift",
                    "Дрейф относительно базовой линии",
                    "Текущее поведение сигнала устойчиво отличается от базовой линии.",
                    bundle,
                    normalizedConfidence(bundle.detection().driftScore().abs(), new BigDecimal("4.000000")),
                    "driftScore=" + formatPlain(bundle.detection().driftScore())
            ));
        }
        if (!bundle.detection().windows().isEmpty()) {
            causes.add(cause(
                    "statistical_outlier_window",
                    "Статистическое окно аномалии",
                    "Последовательные точки вышли за ожидаемый статистический диапазон.",
                    bundle,
                    normalizedConfidence(bundle.detection().zScore() == null ? null : bundle.detection().zScore().abs(), new BigDecimal("4.000000")),
                    "окон=" + bundle.detection().windows().size()
            ));
        }
        for (String metricCode : bundle.profile().affectedMetricCodes().stream().limit(2).toList()) {
            AgentOpsMetricDefinition metric = metrics.get(metricCode);
            AgentOpsMetricGroup group = metric == null ? null : groups.get(metric.getGroupId());
            causes.add(cause(
                    "affected_metric_" + metricCode,
                    "Связь с метрикой " + firstNonBlank(metric == null ? null : metric.getName(), metricCode),
                    "Сигнал связан с метрикой каталога, поэтому отклонение влияет на ее оценку.",
                    bundle,
                    confidenceFromMetric(metric),
                    "метрика=" + metricCode + ", группа=" + firstNonBlank(group == null ? null : group.getName(), group == null ? null : group.getCode())
            ));
        }
        return causes;
    }

    private SignalAnomalyDashboardResponse.PossibleCauseDto cause(
            String code,
            String title,
            String description,
            SignalBundle bundle,
            BigDecimal confidence,
            String evidenceDetails
    ) {
        return SignalAnomalyDashboardResponse.PossibleCauseDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .evidence("критичность=" + bundle.detection().severity()
                        + ", z-оценка=" + formatPlain(bundle.detection().zScore())
                        + ", затронутыеМетрики=" + String.join(",", bundle.profile().affectedMetricCodes())
                        + (evidenceDetails == null || evidenceDetails.isBlank() ? "" : ", " + evidenceDetails))
                .confidence(scaleRatio(confidence))
                .build();
    }

    private List<SignalAnomalyDashboardResponse.SignalAnomalyRecommendedActionDto> recommendedActions(
            SignalBundle bundle,
            Map<String, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        List<SignalAnomalyDashboardResponse.SignalAnomalyRecommendedActionDto> actions = new ArrayList<>();
        long linkedRuns = bundle.currentRows().stream().map(SignalValueRow::runId).filter(Objects::nonNull).distinct().count();
        if (linkedRuns > 0) {
            actions.add(action(
                    "open_run_inspector",
                    "Открыть связанные запуски в инспекторе запусков",
                    "Проверьте входные данные, события трассировки, исходные сигналы и влияние на метрики для запусков в аномальном окне.",
                    priorityFor(bundle.detection().severity()),
                    "drill_down",
                    "Связанные запуски показывают, какие агенты и сценарии сформировали всплеск.",
                    objectMap("linkedRunCount", linkedRuns, "zScore", formatPlain(bundle.detection().zScore())),
                    stringMap("signalCode", bundle.profile().signalCode())
            ));
        }
        for (String metricCode : bundle.profile().affectedMetricCodes().stream().limit(3).toList()) {
            AgentOpsMetricDefinition metric = metrics.get(metricCode);
            AgentOpsMetricGroup group = metric == null ? null : groups.get(metric.getGroupId());
            actions.add(action(
                    "open_metric_risk_" + metricCode,
                    "Открыть риск-дашборд метрики " + firstNonBlank(metric == null ? null : metric.getName(), metricCode),
                    "Проверьте, как аномалия сигнала повлияла на связанную метрику каталога.",
                    priorityFor(bundle.detection().severity()),
                    "metric_risk_dashboard",
                    "Связь сигнал-метрика взята из каталога сигналов и метрик.",
                    objectMap(
                            "metricCode", metricCode,
                            "groupCode", firstNonBlank(group == null ? null : group.getCode()),
                            "signalCode", bundle.profile().signalCode()
                    ),
                    stringMap("signalCode", bundle.profile().signalCode(), "metricCode", metricCode)
            ));
        }
        long brokenQuality = bundle.currentRows().stream().filter(row -> isBrokenQuality(row.qualityStatus())).count();
        if (brokenQuality > 0) {
            actions.add(action(
                    "review_signal_quality_rules",
                    "Проверить правила качества сигнала",
                    "Разберите нарушения качества по этому сигналу и связанным метрикам.",
                    "high",
                    "signal_quality",
                    "Рекомендация основана на фактических статусах качества наблюдений.",
                    objectMap("brokenSignalValues", brokenQuality, "signalCode", bundle.profile().signalCode()),
                    stringMap("signalCode", bundle.profile().signalCode())
            ));
        }
        if (!"normal".equals(bundle.detection().status()) && !"none".equals(bundle.detection().severity())) {
            actions.add(action(
                    "rerun_current_evaluation",
                    "Повторить оценку текущего окна",
                    "Запустите контрольный прогон для тех же агентов и периода, чтобы подтвердить устойчивость аномалии.",
                    priorityFor(bundle.detection().severity()),
                    "evaluation_run",
                    "Повторная оценка использует реальное окно аномалии и снижает риск реакции на единичный выброс.",
                    objectMap("windowCount", bundle.detection().windows().size(), "signalCode", bundle.profile().signalCode()),
                    stringMap("signalCode", bundle.profile().signalCode())
            ));
        }
        return actions;
    }

    private Map<String, Object> objectMap(Object... entries) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < entries.length; index += 2) {
            Object key = entries[index];
            Object value = entries[index + 1];
            if (key != null && value != null) {
                result.put(String.valueOf(key), value);
            }
        }
        return result;
    }

    private Map<String, String> stringMap(String... entries) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int index = 0; index + 1 < entries.length; index += 2) {
            String key = entries[index];
            String value = entries[index + 1];
            if (key != null && value != null) {
                result.put(key, value);
            }
        }
        return result;
    }

    private SignalAnomalyDashboardResponse.SignalAnomalyRecommendedActionDto action(
            String code,
            String title,
            String description,
            String priority,
            String actionType,
            String rationale,
            Map<String, Object> expectedImpact,
            Map<String, String> linkParams
    ) {
        return SignalAnomalyDashboardResponse.SignalAnomalyRecommendedActionDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .priority(priority)
                .actionType(actionType)
                .rationale(rationale)
                .expectedImpact(expectedImpact)
                .linkParams(linkParams)
                .build();
    }

    private SignalAnomalyDashboardResponse.SignalConfidenceRecommendationDto confidenceRecommendation(
            SignalBundle bundle,
            Map<String, AgentOpsMetricDefinition> metrics
    ) {
        BigDecimal current = currentConfidence(bundle, metrics);
        BigDecimal recommended = recommendedConfidence(bundle, current);
        BigDecimal delta = current == null || recommended == null ? null : recommended.subtract(current);
        String reason;
        if (current == null || recommended == null) {
            reason = "Недостаточно данных, чтобы рассчитать рекомендацию по уверенности.";
        } else if (recommended.compareTo(current) < 0) {
            reason = "Рекомендовано снизить уверенность на основе ожидаемого диапазона, качества сигнала и фактических баллов запусков.";
        } else {
            reason = "Дополнительное снижение уверенности не требуется.";
        }
        return SignalAnomalyDashboardResponse.SignalConfidenceRecommendationDto.builder()
                .currentConfidence(scale(current))
                .recommendedConfidence(scale(recommended))
                .confidenceDelta(scale(delta))
                .confidenceLevel(confidenceLevel(recommended))
                .reason(reason)
                .appliedSignals(List.of(bundle.profile().signalCode()))
                .build();
    }

    private BigDecimal currentConfidence(
            SignalBundle bundle,
            Map<String, AgentOpsMetricDefinition> metrics
    ) {
        BigDecimal metricConfidence = average(bundle.profile().affectedMetricCodes().stream()
                .map(metrics::get)
                .filter(Objects::nonNull)
                .map(AgentOpsMetricDefinition::getSourceConfidence)
                .map(this::confidencePercent)
                .filter(Objects::nonNull)
                .toList());
        if (metricConfidence != null) {
            return metricConfidence;
        }
        BigDecimal runScore = average(bundle.currentRows().stream()
                .map(SignalValueRow::runScore)
                .map(this::confidencePercent)
                .filter(Objects::nonNull)
                .toList());
        if (runScore != null) {
            return runScore;
        }
        if (bundle.currentRows().isEmpty()) {
            return null;
        }
        return ratio(healthySignalRows(bundle), bundle.currentRows().size())
                .multiply(BigDecimal.valueOf(100));
    }

    private BigDecimal recommendedConfidence(SignalBundle bundle, BigDecimal current) {
        if (current == null) {
            return null;
        }
        BigDecimal qualityRatio = ratio(healthySignalRows(bundle), bundle.currentRows().size());
        BigDecimal expectedRatio = expectedRangeRatio(bundle);
        BigDecimal runScore = average(bundle.currentRows().stream()
                .map(SignalValueRow::runScore)
                .map(this::confidencePercent)
                .filter(Objects::nonNull)
                .toList());
        BigDecimal recommended = current
                .multiply(minRatio(qualityRatio, expectedRatio))
                .setScale(6, RoundingMode.HALF_UP);
        if (runScore != null && runScore.compareTo(recommended) < 0) {
            recommended = runScore;
        }
        return recommended.max(BigDecimal.ZERO).min(current);
    }

    private long healthySignalRows(SignalBundle bundle) {
        return bundle.currentRows().stream()
                .filter(row -> !isBrokenQuality(row.qualityStatus()))
                .count();
    }

    private BigDecimal expectedRangeRatio(SignalBundle bundle) {
        BigDecimal current = bundle.detection().currentValue();
        if (current == null || current.compareTo(BigDecimal.ZERO) == 0) {
            return BigDecimal.ONE;
        }
        BigDecimal min = bundle.detection().expectedMin();
        BigDecimal max = bundle.detection().expectedMax();
        String direction = normalize(bundle.profile().direction());
        if ("higher_is_better".equals(direction) && min != null && current.compareTo(min) < 0) {
            return current.max(BigDecimal.ZERO).divide(min, 6, RoundingMode.HALF_UP).min(BigDecimal.ONE);
        }
        if (!"higher_is_better".equals(direction) && max != null && current.compareTo(max) > 0) {
            return max.max(BigDecimal.ZERO).divide(current, 6, RoundingMode.HALF_UP).min(BigDecimal.ONE);
        }
        return BigDecimal.ONE;
    }

    private BigDecimal minRatio(BigDecimal first, BigDecimal second) {
        BigDecimal safeFirst = first == null ? BigDecimal.ONE : first;
        BigDecimal safeSecond = second == null ? BigDecimal.ONE : second;
        return safeFirst.min(safeSecond).max(BigDecimal.ZERO).min(BigDecimal.ONE);
    }

    private BigDecimal confidencePercent(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal normalized = value;
        if (normalized.compareTo(BigDecimal.ONE) <= 0) {
            normalized = normalized.multiply(BigDecimal.valueOf(100));
        }
        return normalized.max(BigDecimal.ZERO).min(BigDecimal.valueOf(100));
    }

    private BigDecimal confidenceFromMetric(AgentOpsMetricDefinition metric) {
        BigDecimal confidence = metric == null ? null : metric.getSourceConfidence();
        return confidence == null ? null : scaleRatio(confidence.compareTo(BigDecimal.ONE) <= 0
                ? confidence
                : confidence.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP));
    }

    private BigDecimal normalizedConfidence(BigDecimal value, BigDecimal divisor) {
        if (value == null || divisor == null || divisor.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return value.abs().divide(divisor, 6, RoundingMode.HALF_UP).min(BigDecimal.ONE);
    }

    private BigDecimal ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return BigDecimal.ONE;
        }
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal scaleRatio(BigDecimal value) {
        return value == null ? null : value.max(BigDecimal.ZERO).min(BigDecimal.ONE).setScale(6, RoundingMode.HALF_UP);
    }

    private BigDecimal average(List<BigDecimal> values) {
        List<BigDecimal> safeValues = safeList(values).stream()
                .filter(Objects::nonNull)
                .toList();
        if (safeValues.isEmpty()) {
            return null;
        }
        BigDecimal total = safeValues.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return total.divide(BigDecimal.valueOf(safeValues.size()), 6, RoundingMode.HALF_UP);
    }

    private String confidenceLevel(BigDecimal value) {
        if (value == null) {
            return "unknown";
        }
        if (value.compareTo(new BigDecimal("70")) < 0) {
            return "low";
        }
        return value.compareTo(new BigDecimal("85")) < 0 ? "medium" : "high";
    }

    private List<SignalAnomalyDashboardResponse.RelatedRunDto> relatedRuns(
            List<SignalValueRow> rows,
            SignalMetricAliasService.SignalProfile profile,
            int limit,
            OffsetDateTime start,
            OffsetDateTime end
    ) {
        return rows.stream()
                .filter(row -> between(firstNonNull(row.observedAt(), row.runStartedAt()), start, end))
                .sorted(Comparator.comparing((SignalValueRow row) -> firstNonNull(row.observedAt(), row.runStartedAt()), Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .map(row -> SignalAnomalyDashboardResponse.RelatedRunDto.builder()
                        .runId(row.runId())
                        .scorecardId(row.scorecardId())
                        .projectId(row.projectId())
                        .modelVersionId(row.modelVersionId())
                        .startedAt(firstNonNull(row.runStartedAt(), row.observedAt()))
                        .agentName(row.agentName())
                        .agentLevel(row.agentLevel())
                        .environment(row.environment())
                        .signalValue(scale(row.numericValue()))
                        .formattedSignalValue(formatValue(row.numericValue(), profile.unit()))
                        .score(scale(row.runScore()))
                        .verdict(row.verdict())
                        .anomalyStatus("related")
                        .inspectorPath(inspectorPath(row.runId(), profile.signalCode(), firstMetric(profile.affectedMetricCodes())))
                        .build())
                .toList();
    }

    private List<String> metricCodes(List<SignalValueRow> currentRows, List<SignalValueRow> baselineRows) {
        LinkedHashSet<String> codes = new LinkedHashSet<>();
        for (SignalValueRow row : concat(currentRows, baselineRows)) {
            codes.addAll(jsonService.read(row.usedMetricCodes(), STRING_LIST, List.of()));
            codes.addAll(jsonService.read(row.catalogMetricCodes(), STRING_LIST, List.of()));
        }
        return codes.stream().map(this::normalize).filter(value -> !value.isBlank()).toList();
    }

    private Map<String, List<SignalValueRow>> groupBySignal(List<SignalValueRow> rows) {
        return rows.stream()
                .filter(row -> row.signalCode() != null && !row.signalCode().isBlank())
                .collect(Collectors.groupingBy(row -> normalize(row.signalCode()), LinkedHashMap::new, Collectors.toList()));
    }

    private Optional<SignalBundle> selectedBundle(
            SignalAnomalyDashboardQuery query,
            List<SignalBundle> bundles,
            List<SignalAnomalyDashboardResponse.SignalAnomalyRowDto> anomalies
    ) {
        String selected = normalize(query.signalCode());
        if (!selected.isBlank()) {
            return bundles.stream().filter(bundle -> selected.equals(bundle.profile().signalCode())).findFirst();
        }
        if (!anomalies.isEmpty()) {
            String signalCode = anomalies.get(0).signalCode();
            return bundles.stream().filter(bundle -> signalCode.equals(bundle.profile().signalCode())).findFirst();
        }
        return bundles.stream().findFirst();
    }

    private Periods resolvePeriods(SignalAnomalyDashboardQuery query) {
        Instant end = query.end() == null ? Instant.now() : query.end();
        Instant start = query.start() == null ? end.minus(Duration.ofHours(24)) : query.start();
        if (start.isAfter(end)) {
            throw new IllegalArgumentException("Дата начала периода не может быть позже даты окончания");
        }
        Duration duration = Duration.between(start, end);
        Instant compareEnd = query.compareEnd() == null ? start : query.compareEnd();
        Instant compareStart = query.compareStart() == null ? compareEnd.minus(duration) : query.compareStart();
        if (compareStart.isAfter(compareEnd)) {
            throw new IllegalArgumentException("Дата начала периода базовой линии не может быть позже даты окончания");
        }
        return new Periods(start, end, compareStart, compareEnd);
    }

    private List<SignalValueRow> rowsInWindow(List<SignalValueRow> rows, OffsetDateTime start, OffsetDateTime end) {
        return rows.stream()
                .filter(row -> between(firstNonNull(row.observedAt(), row.runStartedAt()), start, end))
                .toList();
    }

    private boolean between(OffsetDateTime timestamp, OffsetDateTime start, OffsetDateTime end) {
        if (timestamp == null) {
            return false;
        }
        return (start == null || !timestamp.isBefore(start)) && (end == null || !timestamp.isAfter(end));
    }

    private Map<String, String> drillDownParams(String signalCode, OffsetDateTime start, OffsetDateTime end) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("signalCode", signalCode);
        if (start != null) {
            params.put("anomalyStart", start.toInstant().toString());
        }
        if (end != null) {
            params.put("anomalyEnd", end.toInstant().toString());
        }
        return params;
    }

    private String inspectorPath(UUID runId, String signalCode, String metricCode) {
        if (runId == null) {
            return null;
        }
        Map<String, String> params = new LinkedHashMap<>();
        if (signalCode != null) {
            params.put("selectedSignalCode", signalCode);
        }
        if (metricCode != null) {
            params.put("selectedMetricCode", metricCode);
        }
        String query = params.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return "/agentops/run-inspector/" + runId + (query.isBlank() ? "" : "?" + query);
    }

    private BigDecimal confidenceLoss(long active, long critical, long drift, long broken) {
        BigDecimal loss = BigDecimal.valueOf(active * 5L + critical * 12L + drift * 4L + Math.min(broken, 10L) * 2L);
        return scale(loss.min(new BigDecimal("48.00")));
    }

    private String dataFreshness(List<SignalValueRow> currentRows, List<SignalValueRow> baselineRows) {
        if (currentRows.isEmpty()) {
            return "no_runtime_signals";
        }
        return baselineRows.isEmpty() ? "current_signals_without_baseline" : "runtime_signals_with_baseline";
    }

    private String expectedRange(BigDecimal min, BigDecimal max, String unit) {
        if (min == null || max == null) {
            return null;
        }
        return formatValue(min, unit) + " - " + formatValue(max, unit);
    }

    private String formatValue(BigDecimal value, String unit) {
        if (value == null) {
            return null;
        }
        String normalizedUnit = normalize(unit);
        if (List.of("ratio", "pct", "percent", "%").contains(normalizedUnit)) {
            return formatPercentNumber(value.multiply(BigDecimal.valueOf(100)));
        }
        if ("usd".equals(normalizedUnit) || "usd_per_run".equals(normalizedUnit)) {
            return "$" + value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        }
        if ("ms".equals(normalizedUnit)) {
            return value.setScale(0, RoundingMode.HALF_UP).toPlainString() + " ms";
        }
        if ("sec".equals(normalizedUnit) || "s".equals(normalizedUnit)) {
            return value.setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + " s";
        }
        return value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private String formatPercentNumber(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private String formatPlain(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(6, RoundingMode.HALF_UP);
    }

    private BigDecimal bd(double value) {
        return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private boolean matches(String filter, String actual) {
        return filter == null || filter.isBlank() || normalize(filter).equals(normalize(actual));
    }

    private boolean isBrokenQuality(String status) {
        String normalized = normalize(status);
        return !normalized.isBlank()
                && !Set.of("unknown", "ok", "good", "healthy", "high", "passed", "normal").contains(normalized);
    }

    private String impactLevel(String severity) {
        return switch (normalize(severity)) {
            case "critical" -> "very_high";
            case "high" -> "high";
            case "medium" -> "medium";
            default -> "low";
        };
    }

    private String priorityFor(String severity) {
        return switch (normalize(severity)) {
            case "critical", "high" -> "high";
            case "medium" -> "medium";
            default -> "low";
        };
    }

    private int tableLimit(SignalAnomalyDashboardQuery query) {
        return query.limit() <= 0 ? DEFAULT_TABLE_LIMIT : Math.min(query.limit(), 200);
    }

    private int relatedRunLimit(SignalAnomalyDashboardQuery query) {
        return query.relatedRunLimit() <= 0 ? DEFAULT_RELATED_RUN_LIMIT : Math.min(query.relatedRunLimit(), 100);
    }

    private int severityRank(String severity) {
        return switch (normalize(severity)) {
            case "critical" -> 4;
            case "high" -> 3;
            case "medium" -> 2;
            case "low" -> 1;
            default -> 0;
        };
    }

    private OffsetDateTime toOffset(Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private OffsetDateTime latestTimestamp(List<SignalValueRow> rows) {
        return rows.stream()
                .map(row -> firstNonNull(row.observedAt(), row.runStartedAt()))
                .filter(Objects::nonNull)
                .max(Comparator.naturalOrder())
                .orElse(null);
    }

    private String timestampKey(OffsetDateTime timestamp) {
        return timestamp == null ? "unknown" : String.valueOf(timestamp.toInstant().toEpochMilli());
    }

    private <T> T firstNonNull(T first, T second) {
        return first != null ? first : second;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private String firstMetric(List<String> metricCodes) {
        return safeList(metricCodes).stream().findFirst().orElse(null);
    }

    private List<SignalValueRow> concat(List<SignalValueRow> first, List<SignalValueRow> second) {
        List<SignalValueRow> rows = new ArrayList<>();
        rows.addAll(safeList(first));
        rows.addAll(safeList(second));
        return rows;
    }

    private <T> List<T> safeList(List<T> values) {
        return values == null ? List.of() : values;
    }

    private record Periods(
            Instant start,
            Instant end,
            Instant compareStart,
            Instant compareEnd
    ) {
    }

    private record SignalBundle(
            SignalMetricAliasService.SignalProfile profile,
            SignalAnomalyDetectionService.SignalDetectionResult detection,
            List<SignalValueRow> currentRows,
            List<SignalValueRow> baselineRows
    ) {
    }
}
