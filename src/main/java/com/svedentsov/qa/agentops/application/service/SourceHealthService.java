package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.SourceHealthResponse;
import com.svedentsov.qa.agentops.application.query.SourceHealthQuery;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricSourceLink;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricSourceLinkRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.recommendation.entity.AgentOpsRecommendation;
import com.svedentsov.qa.agentops.domain.recommendation.repository.AgentOpsRecommendationRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSourceHealthSnapshot;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.SignalQualityEventType;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalQualityEventRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSourceHealthSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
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
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SourceHealthService {

    private static final int OPEN_EVENT_LIMIT = 10_000;
    private static final int KPI_HISTORY_LIMIT = 200;
    private static final int KPI_HISTORY_POINTS = 12;
    private static final long STALE_SIGNAL_SECONDS = 900L;
    private static final BigDecimal ONE_HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal DEFAULT_LINK_CONFIDENCE = BigDecimal.valueOf(0.75);
    private static final BigDecimal MISSING_RATE_WARNING = BigDecimal.valueOf(0.01);
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final AgentOpsSignalSourceRepository sourceRepository;
    private final AgentOpsSourceHealthSnapshotRepository snapshotRepository;
    private final AgentOpsSignalQualityEventRepository eventRepository;
    private final AgentOpsMetricSourceLinkRepository sourceLinkRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsRawSignalMetricLinkRepository rawSignalMetricLinkRepository;
    private final AgentOpsMetricResultRepository metricResultRepository;
    private final AgentOpsRecommendationRepository recommendationRepository;
    private final AgentOpsJsonService jsonService;

    @Value("${app.agentops.source-health.default-environment:prod}")
    private String defaultSourceHealthEnvironment;

    public Mono<SourceHealthResponse> getDashboard(UUID sourceId, boolean openOnly, int eventLimit) {
        return getDashboard(new SourceHealthQuery(sourceId, openOnly, eventLimit, null, null, null, null, null, false));
    }

    public Mono<SourceHealthResponse> getDashboard(SourceHealthQuery query) {
        SourceHealthQuery safeQuery = query == null
                ? new SourceHealthQuery(null, true, 25, null, null, null, null, null, false)
                : query;
        Mono<List<AgentOpsSignalSource>> sourcesMono = sourceRepository.findByActiveTrueOrderByCodeAsc().collectList();
        Mono<List<AgentOpsRawSignal>> rawSignalsMono = rawSignalRepository.findAllByOrderByCodeAsc().collectList();
        Mono<List<AgentOpsSignalQualityEvent>> displayEventsMono = eventRepository
                .findEvents(
                        safeQuery.sourceId(),
                        safeQuery.openOnly(),
                        safeQuery.safeLimit(),
                        safeQuery.periodStart(),
                        safeQuery.periodEnd(),
                        safeQuery.normalizedEnvironment()
                )
                .collectList();
        Mono<List<AgentOpsSignalQualityEvent>> openEventsMono = eventRepository
                .findEvents(
                        null,
                        true,
                        OPEN_EVENT_LIMIT,
                        safeQuery.periodStart(),
                        safeQuery.periodEnd(),
                        safeQuery.normalizedEnvironment()
                )
                .collectList();

        return Mono.zip(sourcesMono, rawSignalsMono, displayEventsMono, openEventsMono)
                .flatMap(tuple -> {
                    List<AgentOpsSignalSource> sources = tuple.getT1();
                    List<AgentOpsRawSignal> rawSignals = tuple.getT2();
                    List<AgentOpsSignalQualityEvent> displayEvents = tuple.getT3();
                    List<AgentOpsSignalQualityEvent> openEvents = tuple.getT4();
                    List<UUID> sourceIds = sources.stream()
                            .map(AgentOpsSignalSource::getId)
                            .filter(Objects::nonNull)
                            .toList();
                    List<UUID> signalIds = rawSignals.stream()
                            .map(AgentOpsRawSignal::getId)
                            .filter(Objects::nonNull)
                            .toList();

                    Mono<Map<UUID, AgentOpsSourceHealthSnapshot>> snapshotsMono = sourceIds.isEmpty()
                            ? Mono.just(Map.of())
                            : snapshotRepository.findLatestForSources(
                                            sourceIds.toArray(UUID[]::new),
                                            safeQuery.periodStart(),
                                            safeQuery.periodEnd(),
                                            safeQuery.normalizedEnvironment()
                                    )
                                    .collectMap(AgentOpsSourceHealthSnapshot::getSourceId, Function.identity());
                    Mono<Map<UUID, AgentOpsSourceHealthSnapshot>> previousSnapshotsMono = sourceIds.isEmpty()
                            ? Mono.just(Map.of())
                            : snapshotRepository.findPreviousForSources(
                                            sourceIds.toArray(UUID[]::new),
                                            previousPeriodAnchor(safeQuery),
                                            safeQuery.normalizedEnvironment()
                                    )
                            .collectMap(AgentOpsSourceHealthSnapshot::getSourceId, Function.identity());
                    Mono<List<AgentOpsMetricSourceLink>> sourceLinksMono = sourceIds.isEmpty()
                            ? Mono.just(List.of())
                            : sourceLinkRepository.findBySourceIds(sourceIds.toArray(UUID[]::new)).collectList();
                    Mono<List<AgentOpsRawSignalMetricLink>> rawLinksMono = signalIds.isEmpty()
                            ? Mono.just(List.of())
                            : rawSignalMetricLinkRepository.findBySignalIds(signalIds.toArray(UUID[]::new)).collectList();
                    Mono<List<AgentOpsSourceHealthSnapshot>> historySnapshotsMono = sourceIds.isEmpty()
                            ? Mono.just(List.of())
                            : snapshotRepository.findHistoryForSources(
                                            sourceIds.toArray(UUID[]::new),
                                            safeQuery.periodStart(),
                                            safeQuery.periodEnd(),
                                            safeQuery.normalizedEnvironment(),
                                            KPI_HISTORY_LIMIT
                                    )
                                    .collectList();

                    return Mono.zip(snapshotsMono, previousSnapshotsMono, sourceLinksMono, rawLinksMono, historySnapshotsMono)
                            .flatMap(metadataTuple -> loadMetadata(
                                    rawSignals,
                                    metadataTuple.getT3(),
                                    metadataTuple.getT4()
                            ).flatMap(metadata -> loadAgentResults(metadata, safeQuery)
                                    .map(agentResults -> buildResponse(
                                            safeQuery,
                                            sources,
                                            rawSignals,
                                            displayEvents,
                                            openEvents,
                                            metadataTuple.getT1(),
                                            metadataTuple.getT2(),
                                            metadataTuple.getT5(),
                                            metadata.withAgentResults(agentResults)
                                    ))));
                });
    }

    public Mono<Integer> recalculateSnapshots() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return sourceRepository.findByActiveTrueOrderByCodeAsc()
                .collectList()
                .flatMapMany(sources -> rawSignalRepository.findAllByOrderByCodeAsc()
                        .collectList()
                        .flatMapMany(rawSignals -> {
                            List<UUID> sourceIds = sources.stream()
                                    .map(AgentOpsSignalSource::getId)
                                    .filter(Objects::nonNull)
                                    .toList();
                            List<UUID> signalIds = rawSignals.stream()
                                    .map(AgentOpsRawSignal::getId)
                                    .filter(Objects::nonNull)
                                    .toList();
                            Mono<List<AgentOpsSignalQualityEvent>> openEventsMono = eventRepository
                                    .findEvents(null, true, OPEN_EVENT_LIMIT)
                                    .collectList();
                            Mono<List<AgentOpsMetricSourceLink>> sourceLinksMono = sourceIds.isEmpty()
                                    ? Mono.just(List.of())
                                    : sourceLinkRepository.findBySourceIds(sourceIds.toArray(UUID[]::new)).collectList();
                            Mono<List<AgentOpsRawSignalMetricLink>> rawLinksMono = signalIds.isEmpty()
                                    ? Mono.just(List.of())
                                    : rawSignalMetricLinkRepository.findBySignalIds(signalIds.toArray(UUID[]::new)).collectList();
                            return Mono.zip(openEventsMono, sourceLinksMono, rawLinksMono)
                                    .flatMapMany(tuple -> loadMetadata(rawSignals, tuple.getT2(), tuple.getT3())
                                            .flatMapMany(metadata -> synchronizeQualityEvents(sources, rawSignals, tuple.getT1(), metadata, now)
                                                    .flatMapMany(effectiveOpenEvents -> Flux.fromIterable(sources)
                                                            .map(source -> snapshotFromSignals(
                                                                    source,
                                                                    rawSignalsForSource(rawSignals, source.getId()),
                                                                    eventsForSource(effectiveOpenEvents, source.getId()),
                                                                    metadata.sourceMetadata().getOrDefault(source.getId(), SourceMetadata.empty()),
                                                                    now
                                                            ))
                                                            .flatMap(snapshot -> snapshotRepository.save(snapshot)
                                                                    .flatMap(saved -> ensureRecommendationFor(sourceById(sources, saved.getSourceId()), saved).thenReturn(saved))))));
                        }))
                .count()
                .map(Long::intValue);
    }

    private SourceHealthResponse buildResponse(
            SourceHealthQuery query,
            List<AgentOpsSignalSource> sources,
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsSignalQualityEvent> displayEvents,
            List<AgentOpsSignalQualityEvent> openEvents,
            Map<UUID, AgentOpsSourceHealthSnapshot> snapshots,
            Map<UUID, AgentOpsSourceHealthSnapshot> previousSnapshots,
            List<AgentOpsSourceHealthSnapshot> historySnapshots,
            DashboardMetadata metadata
    ) {
        OffsetDateTime now = query.periodEnd() == null ? OffsetDateTime.now(ZoneOffset.UTC) : query.periodEnd();
        Map<UUID, List<AgentOpsRawSignal>> rawSignalsBySource = rawSignals.stream()
                .filter(signal -> signal.getSourceId() != null)
                .collect(Collectors.groupingBy(AgentOpsRawSignal::getSourceId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AgentOpsSignalQualityEvent>> openEventsBySource = openEvents.stream()
                .filter(event -> event.getSourceId() != null)
                .collect(Collectors.groupingBy(AgentOpsSignalQualityEvent::getSourceId, LinkedHashMap::new, Collectors.toList()));

        List<RowWithStats> allRows = sources.stream()
                .map(source -> {
                    List<AgentOpsRawSignal> sourceSignals = rawSignalsBySource.getOrDefault(source.getId(), List.of());
                    List<AgentOpsSignalQualityEvent> sourceOpenEvents = openEventsBySource.getOrDefault(source.getId(), List.of());
                    SourceMetadata sourceMetadata = metadata.sourceMetadata().getOrDefault(source.getId(), SourceMetadata.empty());
                    SourceProblemStats stats = problemStats(sourceSignals, sourceOpenEvents, sourceMetadata, now);
                    return new RowWithStats(mapSource(source, snapshots.get(source.getId()), sourceMetadata, stats, now), stats);
                })
                .toList();

        List<SourceHealthResponse.SourceHealthRowDto> filteredRows = allRows.stream()
                .filter(row -> matchesRisk(row.row(), query.normalizedRiskLevel()))
                .filter(row -> matchesDomain(row.row(), query.normalizedDomain()))
                .filter(row -> !query.problemOnly() || isProblemRow(row.row()))
                .sorted(rowComparator())
                .map(RowWithStats::row)
                .toList();
        UUID selectedSourceId = selectedSourceId(query.sourceId(), filteredRows);

        List<SourceHealthResponse.SourceImpactDto> impactAnalysis = buildImpactAnalysis(sources, snapshots, metadata);

        return SourceHealthResponse.builder()
                .summary(buildSummary(query, filteredRows, displayEvents, selectedSourceId))
                .kpis(buildKpis(sources, rawSignals, openEvents, snapshots, previousSnapshots, historySnapshots, metadata, now))
                .filters(buildFilters(query, sources, allRows, snapshots.values(), historySnapshots, displayEvents, openEvents))
                .sources(filteredRows)
                .events(displayEvents.stream().map(this::mapEvent).toList())
                .impactAnalysis(impactAnalysis)
                .confidenceImpact(buildConfidenceImpact(impactAnalysis, snapshots, metadata))
                .metricsUnderThreat(buildMetricsUnderThreat(sources, snapshots, metadata))
                .selectedSourceImpact(buildSelectedSourceImpact(selectedSourceId, sources, snapshots, metadata))
                .problemBreakdown(buildProblemBreakdown(rawSignals, openEvents, metadata, now))
                .build();
    }

    private SourceHealthResponse.SourceHealthSummaryDto buildSummary(
            SourceHealthQuery query,
            List<SourceHealthResponse.SourceHealthRowDto> rows,
            List<AgentOpsSignalQualityEvent> displayEvents,
            UUID selectedSourceId
    ) {
        OffsetDateTime updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
        long totalSignals = rows.stream()
                .map(SourceHealthResponse.SourceHealthRowDto::signalsCount)
                .filter(Objects::nonNull)
                .reduce(0L, Long::sum);
        int highRiskSources = (int) rows.stream()
                .filter(row -> isHighRisk(row.riskLevel()))
                .count();
        int openEvents = (int) displayEvents.stream()
                .filter(event -> event.getResolvedAt() == null)
                .count();
        return SourceHealthResponse.SourceHealthSummaryDto.builder()
                .periodStart(query.periodStart())
                .periodEnd(query.periodEnd())
                .environment(query.normalizedEnvironment())
                .updatedAt(updatedAt)
                .totalSources(rows.size())
                .highRiskSources(highRiskSources)
                .totalSignals(totalSignals)
                .openEvents(openEvents)
                .selectedSourceId(selectedSourceId)
                .build();
    }

    private List<SourceHealthResponse.SourceHealthKpiDto> buildKpis(
            List<AgentOpsSignalSource> sources,
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsSignalQualityEvent> openEvents,
            Map<UUID, AgentOpsSourceHealthSnapshot> snapshots,
            Map<UUID, AgentOpsSourceHealthSnapshot> previousSnapshots,
            List<AgentOpsSourceHealthSnapshot> historySnapshots,
            DashboardMetadata metadata,
            OffsetDateTime now
    ) {
        long sourcesWithSnapshot = sources.stream()
                .map(AgentOpsSignalSource::getId)
                .filter(snapshots::containsKey)
                .count();
        long freshSignals = rawSignals.stream()
                .filter(signal -> !isStaleSignal(signal, now))
                .count();
        BigDecimal missingRate = average(rawSignals.stream()
                .map(AgentOpsRawSignal::getMissingRate)
                .filter(Objects::nonNull)
                .toList()).multiply(ONE_HUNDRED);
        long schemaIssues = openEvents.stream().filter(this::isSchemaIssue).count();
        long brokenPipelines = openEvents.stream().filter(this::isBrokenPipeline).count();
        long staleSignals = rawSignals.stream().filter(signal -> isStaleSignal(signal, now)).count();
        long unmappedSignals = rawSignals.stream()
                .filter(signal -> isUnmappedSignal(signal, metadata))
                .count();
        BigDecimal sourceHealthScore = sourceHealthScore(snapshots);
        BigDecimal previousSourceHealthScore = sourceHealthScore(previousSnapshots);
        BigDecimal evaluationConfidence = evaluationConfidence(snapshots, metadata);
        BigDecimal previousEvaluationConfidence = evaluationConfidence(previousSnapshots, metadata);
        BigDecimal schemaConsistency = rawSignals.isEmpty()
                ? ONE_HUNDRED
                : ONE_HUNDRED.subtract(percent(schemaIssues, rawSignals.size())).max(BigDecimal.ZERO);
        BigDecimal sourceCoverage = percent(sourcesWithSnapshot, sources.size());
        BigDecimal previousSourceCoverage = percent(previousSnapshots.size(), sources.size());
        Map<String, List<SourceHealthResponse.KpiHistoryPointDto>> history = buildKpiHistory(
                sources,
                historySnapshots,
                metadata
        );

        return attachHistory(List.of(
                kpi("source_health_score", "Source Health Score", sourceHealthScore, "score", delta(sourceHealthScore, previousSourceHealthScore), statusAtLeast(sourceHealthScore, 90, 75),
                        "Average health score across active signal sources"),
                kpi("source_coverage", "Покрытие источников", sourceCoverage, "%", delta(sourceCoverage, previousSourceCoverage), statusAtLeast(sourceCoverage, 95, 85),
                        "Активные источники с актуальным снимком здоровья"),
                kpi("signal_freshness", "Свежесть сигналов", percent(freshSignals, rawSignals.size()), "%", null, statusAtLeast(percent(freshSignals, rawSignals.size()), 95, 85),
                        "Сырые сигналы в пределах порога свежести"),
                kpi("missing_rate", "Доля пропусков", scale(missingRate), "%", null, statusAtMost(missingRate, 1, 3),
                        "Средняя доля пропусков по сырым сигналам"),
                kpi("schema_consistency", "Согласованность схем", scale(schemaConsistency), "%", null, statusAtLeast(schemaConsistency, 98, 95),
                        "Оценка совместимости схем для активных сигналов"),
                kpi("broken_pipelines", "Сломанные пайплайны", BigDecimal.valueOf(brokenPipelines), "count", null, brokenPipelines == 0 ? "success" : "danger",
                        "Открытые сбои синхронизации источников или пайплайнов"),
                kpi("unmapped_signals", "Неразмеченные сигналы", BigDecimal.valueOf(unmappedSignals), "count", null, unmappedSignals == 0 ? "success" : "warning",
                        "Сырые сигналы без привязки к метрикам AgentOps"),
                kpi("stale_signals", "Устаревшие сигналы", BigDecimal.valueOf(staleSignals), "count", null, staleSignals == 0 ? "success" : "warning",
                        "Сигналы старше операционного порога свежести"),
                kpi("evaluation_confidence", "Достоверность оценок", scale(evaluationConfidence), "%", delta(evaluationConfidence, previousEvaluationConfidence), statusAtLeast(evaluationConfidence, 90, 75),
                        "Средняя достоверность по снимкам здоровья источников")
        ), history);
    }

    private SourceHealthResponse.SourceHealthKpiDto kpi(
            String code,
            String title,
            BigDecimal value,
            String unit,
            BigDecimal delta,
            String status,
            String description
    ) {
        return SourceHealthResponse.SourceHealthKpiDto.builder()
                .code(code)
                .title(title)
                .value(scale(value))
                .unit(unit)
                .delta(delta)
                .trend(trend(delta))
                .status(status)
                .description(description)
                .build();
    }

    private List<SourceHealthResponse.SourceHealthKpiDto> attachHistory(
            List<SourceHealthResponse.SourceHealthKpiDto> kpis,
            Map<String, List<SourceHealthResponse.KpiHistoryPointDto>> history
    ) {
        return kpis.stream()
                .map(kpi -> SourceHealthResponse.SourceHealthKpiDto.builder()
                        .code(kpi.code())
                        .title(kpi.title())
                        .value(kpi.value())
                        .unit(kpi.unit())
                        .delta(kpi.delta())
                        .trend(kpi.trend())
                        .status(kpi.status())
                        .description(kpi.description())
                        .history(history.getOrDefault(kpi.code(), List.of()))
                        .build())
                .toList();
    }

    private Map<String, List<SourceHealthResponse.KpiHistoryPointDto>> buildKpiHistory(
            List<AgentOpsSignalSource> sources,
            List<AgentOpsSourceHealthSnapshot> historySnapshots,
            DashboardMetadata metadata
    ) {
        Map<String, List<AgentOpsSourceHealthSnapshot>> snapshotsByTime = historySnapshots.stream()
                .filter(snapshot -> snapshot.getPeriodEnd() != null || snapshot.getCalculatedAt() != null)
                .collect(Collectors.groupingBy(
                        snapshot -> historyTimestamp(snapshot).toString(),
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        List<Map.Entry<String, List<AgentOpsSourceHealthSnapshot>>> buckets = snapshotsByTime.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .skip(Math.max(0, snapshotsByTime.size() - KPI_HISTORY_POINTS))
                .toList();
        Map<String, List<SourceHealthResponse.KpiHistoryPointDto>> result = new LinkedHashMap<>();
        result.put("source_coverage", snapshotHistory(buckets, values -> percent(
                values.stream().map(AgentOpsSourceHealthSnapshot::getSourceId).filter(Objects::nonNull).distinct().count(),
                sources.size()
        )));
        result.put("source_health_score", snapshotHistory(buckets, values -> average(values.stream()
                .map(AgentOpsSourceHealthSnapshot::getHealthScore)
                .toList())));
        result.put("evaluation_confidence", snapshotHistory(buckets, values -> average(values.stream()
                .map(AgentOpsSourceHealthSnapshot::getHealthScore)
                .map(score -> score == null ? null : score.multiply(averageLinkConfidence(metadata)))
                .toList())));
        result.put("signal_freshness", snapshotHistory(buckets, values -> {
            long totalSignals = sumSignalsCount(values);
            long staleSignals = sumSnapshotDetail(values, "staleSignals").longValue();
            long freshSignals = Math.max(totalSignals - staleSignals, 0);
            return percent(freshSignals, totalSignals);
        }));
        result.put("missing_rate", snapshotHistory(buckets, values -> average(values.stream()
                .map(AgentOpsSourceHealthSnapshot::getErrorRatePercent)
                .toList())));
        result.put("schema_consistency", snapshotHistory(buckets, values -> {
            long totalSignals = sumSignalsCount(values);
            long schemaErrors = sumSnapshotDetail(values, "schemaErrors").longValue();
            return ONE_HUNDRED.subtract(percent(schemaErrors, totalSignals)).max(BigDecimal.ZERO);
        }));
        result.put("broken_pipelines", snapshotHistory(buckets, values -> sumSnapshotDetail(values, "brokenPipelines")));
        result.put("unmapped_signals", snapshotHistory(buckets, values -> sumSnapshotDetail(values, "unmappedSignals")));
        result.put("stale_signals", snapshotHistory(buckets, values -> sumSnapshotDetail(values, "staleSignals")));
        return result;
    }

    private List<SourceHealthResponse.KpiHistoryPointDto> snapshotHistory(
            List<Map.Entry<String, List<AgentOpsSourceHealthSnapshot>>> buckets,
            Function<List<AgentOpsSourceHealthSnapshot>, BigDecimal> valueResolver
    ) {
        return buckets.stream()
                .map(entry -> SourceHealthResponse.KpiHistoryPointDto.builder()
                        .timestamp(OffsetDateTime.parse(entry.getKey()))
                        .value(scale(valueResolver.apply(entry.getValue())))
                        .build())
                .toList();
    }

    private long sumSignalsCount(List<AgentOpsSourceHealthSnapshot> snapshots) {
        return snapshots.stream()
                .map(AgentOpsSourceHealthSnapshot::getSignalsCount)
                .filter(Objects::nonNull)
                .reduce(0L, Long::sum);
    }

    private BigDecimal sumSnapshotDetail(List<AgentOpsSourceHealthSnapshot> snapshots, String key) {
        return snapshots.stream()
                .map(snapshot -> snapshotDetailNumber(snapshot, key))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal snapshotDetailNumber(AgentOpsSourceHealthSnapshot snapshot, String key) {
        Map<String, Object> details = jsonService.read(snapshot.getDetails(), MAP_TYPE, Map.of());
        Object value = details.get(key);
        if (value instanceof Number number) {
            return new BigDecimal(number.toString());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return BigDecimal.ZERO;
            }
        }
        return BigDecimal.ZERO;
    }

    private OffsetDateTime historyTimestamp(AgentOpsSourceHealthSnapshot snapshot) {
        if (snapshot.getPeriodEnd() != null) {
            return snapshot.getPeriodEnd();
        }
        return snapshot.getCalculatedAt();
    }

    private SourceHealthResponse.SourceHealthFiltersDto buildFilters(
            SourceHealthQuery query,
            List<AgentOpsSignalSource> sources,
            List<RowWithStats> rows,
            Iterable<AgentOpsSourceHealthSnapshot> latestSnapshots,
            List<AgentOpsSourceHealthSnapshot> historySnapshots,
            List<AgentOpsSignalQualityEvent> displayEvents,
            List<AgentOpsSignalQualityEvent> openEvents
    ) {
        List<String> domains = rows.stream()
                .flatMap(row -> row.row().domains().stream())
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .sorted(String::compareToIgnoreCase)
                .toList();
        LinkedHashSet<String> environments = new LinkedHashSet<>();
        environments.add("all");
        addFilterValue(environments, query.normalizedEnvironment());
        latestSnapshots.forEach(snapshot -> addFilterValue(environments, snapshot.getEnvironment()));
        historySnapshots.forEach(snapshot -> addFilterValue(environments, snapshot.getEnvironment()));
        displayEvents.forEach(event -> addFilterValue(environments, event.getEnvironment()));
        openEvents.forEach(event -> addFilterValue(environments, event.getEnvironment()));

        LinkedHashSet<String> riskLevels = new LinkedHashSet<>();
        riskLevels.add("all");
        rows.forEach(row -> addFilterValue(riskLevels, row.row().riskLevel()));

        return SourceHealthResponse.SourceHealthFiltersDto.builder()
                .environments(List.copyOf(environments))
                .domains(domains)
                .riskLevels(List.copyOf(riskLevels))
                .sources(sources.stream()
                        .map(source -> SourceHealthResponse.SourceFilterDto.builder()
                                .sourceId(source.getId())
                                .code(source.getCode())
                                .name(source.getName())
                                .build())
                        .toList())
                .build();
    }

    private void addFilterValue(LinkedHashSet<String> values, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if ("all".equals(normalized)) {
            return;
        }
        values.add(normalized);
    }

    private SourceHealthResponse.SourceHealthRowDto mapSource(
            AgentOpsSignalSource source,
            AgentOpsSourceHealthSnapshot snapshot,
            SourceMetadata metadata,
            SourceProblemStats stats,
            OffsetDateTime now
    ) {
        OffsetDateTime lastSyncAt = snapshot == null ? null : snapshot.getLastSyncAt();
        return SourceHealthResponse.SourceHealthRowDto.builder()
                .sourceId(source.getId())
                .code(source.getCode())
                .name(source.getName())
                .sourceType(source.getSourceType())
                .owner(source.getOwner())
                .schemaVersion(snapshot == null ? source.getSchemaVersion() : snapshot.getSchemaVersion())
                .healthScore(snapshot == null ? null : snapshot.getHealthScore())
                .riskLevel(snapshot == null ? "unknown" : snapshot.getRiskLevel())
                .signalsCount(snapshot == null ? (long) metadata.rawSignals().size() : snapshot.getSignalsCount())
                .metricsUsedCount(snapshot == null ? metadata.metricCount() : snapshot.getMetricsUsedCount())
                .completenessPercent(snapshot == null ? null : snapshot.getCompletenessPercent())
                .freshnessP95Seconds(snapshot == null ? null : snapshot.getFreshnessP95Seconds())
                .errorRatePercent(snapshot == null ? null : snapshot.getErrorRatePercent())
                .lastSyncAt(lastSyncAt)
                .lastSyncAgeSeconds(lastSyncAt == null ? null : Math.max(0, Duration.between(lastSyncAt, now).toSeconds()))
                .affectedMetricsCount(metadata.metricCount())
                .openEventCount(stats.openEvents())
                .problemCount(stats.total())
                .domains(metadata.domains())
                .problemTypes(stats.problemTypes())
                .build();
    }

    private SourceHealthResponse.SignalQualityEventDto mapEvent(AgentOpsSignalQualityEvent event) {
        return SourceHealthResponse.SignalQualityEventDto.builder()
                .id(event.getId())
                .sourceId(event.getSourceId())
                .eventType(event.getEventType())
                .severity(event.getSeverity())
                .title(event.getTitle())
                .description(event.getDescription())
                .detectedAt(event.getDetectedAt())
                .resolvedAt(event.getResolvedAt())
                .build();
    }

    private List<SourceHealthResponse.SourceImpactDto> buildImpactAnalysis(
            List<AgentOpsSignalSource> sources,
            Map<UUID, AgentOpsSourceHealthSnapshot> snapshots,
            DashboardMetadata metadata
    ) {
        return sources.stream()
                .map(source -> {
                    AgentOpsSourceHealthSnapshot snapshot = snapshots.get(source.getId());
                    SourceMetadata sourceMetadata = metadata.sourceMetadata().getOrDefault(source.getId(), SourceMetadata.empty());
                    String riskLevel = snapshot == null ? "unknown" : snapshot.getRiskLevel();
                    return SourceHealthResponse.SourceImpactDto.builder()
                            .sourceId(source.getId())
                            .sourceCode(source.getCode())
                            .sourceName(source.getName())
                            .riskLevel(riskLevel)
                            .affectedMetricGroups(sourceMetadata.groupCodes())
                            .affectedMetrics(sourceMetadata.metricCodes())
                            .confidenceDropPercent(confidenceDrop(snapshot, sourceMetadata))
                            .verdictImpact(verdictImpact(riskLevel))
                            .build();
                })
                .sorted(Comparator.comparing(
                        SourceHealthResponse.SourceImpactDto::confidenceDropPercent,
                        Comparator.nullsLast(Comparator.reverseOrder())
                ))
                .toList();
    }

    private SourceHealthResponse.ConfidenceImpactDto buildConfidenceImpact(
            List<SourceHealthResponse.SourceImpactDto> impactAnalysis,
            Map<UUID, AgentOpsSourceHealthSnapshot> snapshots,
            DashboardMetadata metadata
    ) {
        BigDecimal currentConfidence = evaluationConfidence(snapshots, metadata);
        BigDecimal sourceHealthScore = sourceHealthScore(snapshots);
        List<SourceHealthResponse.NegativeSourceImpactDto> topNegativeSources = impactAnalysis.stream()
                .filter(impact -> defaultNumber(impact.confidenceDropPercent(), BigDecimal.ZERO).compareTo(BigDecimal.ZERO) > 0)
                .limit(5)
                .map(this::negativeSourceImpact)
                .toList();
        return SourceHealthResponse.ConfidenceImpactDto.builder()
                .currentConfidence(scale(currentConfidence))
                .confidenceLevel(confidenceLevel(currentConfidence))
                .sourceHealthScore(scale(sourceHealthScore))
                .explanation(confidenceExplanation(currentConfidence, topNegativeSources))
                .topNegativeSources(topNegativeSources)
                .build();
    }

    private List<SourceHealthResponse.MetricUnderThreatDto> buildMetricsUnderThreat(
            List<AgentOpsSignalSource> sources,
            Map<UUID, AgentOpsSourceHealthSnapshot> snapshots,
            DashboardMetadata metadata
    ) {
        Map<UUID, AgentOpsSignalSource> sourcesById = sources.stream()
                .filter(source -> source.getId() != null)
                .collect(Collectors.toMap(AgentOpsSignalSource::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<String, MetricThreatAccumulator> accumulators = new LinkedHashMap<>();

        for (Map.Entry<UUID, SourceMetadata> entry : metadata.sourceMetadata().entrySet()) {
            UUID sourceId = entry.getKey();
            AgentOpsSourceHealthSnapshot snapshot = snapshots.get(sourceId);
            if (snapshot == null) {
                continue;
            }
            BigDecimal drop = confidenceDrop(snapshot, entry.getValue());
            if (!isThreateningSource(snapshot.getRiskLevel(), drop)) {
                continue;
            }
            AgentOpsSignalSource source = sourcesById.get(sourceId);
            SourceHealthResponse.NegativeSourceImpactDto sourceImpact = SourceHealthResponse.NegativeSourceImpactDto.builder()
                    .sourceId(sourceId)
                    .sourceCode(source == null ? null : source.getCode())
                    .sourceName(source == null ? null : source.getName())
                    .riskLevel(snapshot.getRiskLevel())
                    .confidenceDropPercent(drop)
                    .affectedMetricsCount(entry.getValue().metricCount())
                    .build();

            for (MetricMetadata metric : entry.getValue().metrics()) {
                String key = metric.metric().getId() == null ? metric.metric().getCode() : metric.metric().getId().toString();
                MetricThreatAccumulator accumulator = accumulators.computeIfAbsent(
                        key,
                        ignored -> new MetricThreatAccumulator(metric, new ArrayList<>())
                );
                accumulator.sources().add(sourceImpact);
            }
        }

        return accumulators.values().stream()
                .map(accumulator -> {
                    String riskLevel = highestRisk(accumulator.sources().stream()
                            .map(SourceHealthResponse.NegativeSourceImpactDto::riskLevel)
                            .toList());
                    AgentOpsMetricDefinition metric = accumulator.metric().metric();
                    AgentOpsMetricGroup group = accumulator.metric().group();
                    return SourceHealthResponse.MetricUnderThreatDto.builder()
                            .metricId(metric.getId())
                            .metricCode(metric.getCode())
                            .metricName(metric.getName())
                            .groupCode(group == null ? null : group.getCode())
                            .groupName(group == null ? null : displayGroupName(group))
                            .riskLevel(riskLevel)
                            .affectedSources(accumulator.sources().stream()
                                    .sorted(Comparator.comparing(
                                            SourceHealthResponse.NegativeSourceImpactDto::confidenceDropPercent,
                                            Comparator.nullsLast(Comparator.reverseOrder())
                                    ))
                                    .toList())
                            .sourceCount(accumulator.sources().size())
                            .reason("Metric depends on degraded signal sources")
                            .build();
                })
                .sorted(Comparator.comparingInt((SourceHealthResponse.MetricUnderThreatDto threat) -> riskRank(threat.riskLevel())).reversed()
                        .thenComparing(threat -> threat.affectedSources().stream()
                                .map(SourceHealthResponse.NegativeSourceImpactDto::confidenceDropPercent)
                                .filter(Objects::nonNull)
                                .max(BigDecimal::compareTo)
                                .orElse(BigDecimal.ZERO), Comparator.reverseOrder()))
                .limit(14)
                .toList();
    }

    private SourceHealthResponse.NegativeSourceImpactDto negativeSourceImpact(SourceHealthResponse.SourceImpactDto impact) {
        return SourceHealthResponse.NegativeSourceImpactDto.builder()
                .sourceId(impact.sourceId())
                .sourceCode(impact.sourceCode())
                .sourceName(impact.sourceName())
                .riskLevel(impact.riskLevel())
                .confidenceDropPercent(impact.confidenceDropPercent())
                .affectedMetricsCount(impact.affectedMetrics() == null ? 0 : impact.affectedMetrics().size())
                .build();
    }

    private SourceHealthResponse.SelectedSourceImpactDto buildSelectedSourceImpact(
            UUID selectedSourceId,
            List<AgentOpsSignalSource> sources,
            Map<UUID, AgentOpsSourceHealthSnapshot> snapshots,
            DashboardMetadata metadata
    ) {
        if (selectedSourceId == null) {
            return null;
        }
        AgentOpsSignalSource selectedSource = sources.stream()
                .filter(source -> selectedSourceId.equals(source.getId()))
                .findFirst()
                .orElse(null);
        if (selectedSource == null) {
            return null;
        }
        AgentOpsSourceHealthSnapshot snapshot = snapshots.get(selectedSourceId);
        SourceMetadata sourceMetadata = metadata.sourceMetadata().getOrDefault(selectedSourceId, SourceMetadata.empty());
        String riskLevel = snapshot == null ? "unknown" : snapshot.getRiskLevel();
        BigDecimal healthScore = snapshot == null ? BigDecimal.valueOf(75) : defaultNumber(snapshot.getHealthScore(), BigDecimal.valueOf(75));
        BigDecimal degradationPenalty = degradationPenalty(riskLevel);
        List<SourceHealthResponse.MetricImpactDto> metricImpacts = sourceMetadata.metrics().stream()
                .map(metric -> metricImpact(metric, healthScore, degradationPenalty))
                .sorted(Comparator.comparing(SourceHealthResponse.MetricImpactDto::confidenceDrop, Comparator.nullsLast(Comparator.reverseOrder())))
                .toList();
        BigDecimal currentConfidence = average(metricImpacts.stream()
                .map(SourceHealthResponse.MetricImpactDto::currentReliability)
                .toList());
        if (metricImpacts.isEmpty()) {
            currentConfidence = healthScore;
        }
        BigDecimal degradedConfidence = average(metricImpacts.stream()
                .map(SourceHealthResponse.MetricImpactDto::degradedReliability)
                .toList());
        if (metricImpacts.isEmpty()) {
            degradedConfidence = healthScore.multiply(BigDecimal.ONE.subtract(degradationPenalty));
        }
        BigDecimal confidenceDelta = currentConfidence.subtract(degradedConfidence).max(BigDecimal.ZERO);
        String impactLevel = impactLevel(riskLevel, confidenceDelta);
        List<String> domains = sourceMetadata.domains();
        return SourceHealthResponse.SelectedSourceImpactDto.builder()
                .sourceId(selectedSource.getId())
                .sourceCode(selectedSource.getCode())
                .sourceName(selectedSource.getName())
                .riskLevel(riskLevel)
                .impactLevel(impactLevel)
                .currentConfidence(scale(currentConfidence))
                .degradedConfidence(scale(degradedConfidence))
                .confidenceDelta(scale(confidenceDelta))
                .affectedDomains(domains)
                .affectedAgents(affectedAgents(domains, sourceMetadata.groupCodes(), sourceMetadata.metricCodes(), metadata.agentResults(), impactLevel))
                .metricImpacts(metricImpacts)
                .recommendedActions(recommendedActions(selectedSource, riskLevel, impactLevel, confidenceDelta))
                .explanation("Влияние рассчитывается по здоровью источника, доверию связей источник-метрика и доменам связанных метрик.")
                .build();
    }

    private SourceHealthResponse.MetricImpactDto metricImpact(
            MetricMetadata metadata,
            BigDecimal healthScore,
            BigDecimal degradationPenalty
    ) {
        BigDecimal linkConfidencePercent = clamp01(defaultNumber(metadata.linkConfidence(), DEFAULT_LINK_CONFIDENCE)).multiply(ONE_HUNDRED);
        BigDecimal currentReliability = healthScore.multiply(linkConfidencePercent).divide(ONE_HUNDRED, 6, RoundingMode.HALF_UP);
        BigDecimal degradedReliability = currentReliability.multiply(BigDecimal.ONE.subtract(degradationPenalty));
        BigDecimal confidenceDrop = currentReliability.subtract(degradedReliability).max(BigDecimal.ZERO);
        AgentOpsMetricDefinition metric = metadata.metric();
        AgentOpsMetricGroup group = metadata.group();
        return SourceHealthResponse.MetricImpactDto.builder()
                .metricId(metric.getId())
                .metricCode(metric.getCode())
                .metricName(metric.getName())
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : displayGroupName(group))
                .currentReliability(scale(currentReliability))
                .degradedReliability(scale(degradedReliability))
                .confidenceDrop(scale(confidenceDrop))
                .impactLevel(impactLevel(null, confidenceDrop))
                .domains(metadata.domains())
                .build();
    }

    private List<SourceHealthResponse.AffectedAgentDto> affectedAgents(
            List<String> domains,
            List<String> groupCodes,
            List<String> metricCodes,
            List<AgentOpsMetricResult> agentResults,
            String defaultImpactLevel
    ) {
        Map<String, String> agents = new LinkedHashMap<>();
        Set<String> impactedMetricCodes = metricCodes.stream()
                .filter(Objects::nonNull)
                .map(value -> value.toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(LinkedHashSet::new));
        agentResults.stream()
                .filter(result -> result.getAgentName() != null && !result.getAgentName().isBlank())
                .filter(result -> impactedMetricCodes.contains(defaultString(result.getMetricCode()).toLowerCase(Locale.ROOT)))
                .forEach(result -> agents.putIfAbsent(
                        result.getAgentName(),
                        "свежий результат скоринга использует затронутую метрику " + result.getMetricCode()
                ));
        List<String> normalizedDomains = domains.stream().map(value -> value.toLowerCase(Locale.ROOT)).toList();
        List<String> normalizedGroups = groupCodes.stream().map(value -> value.toLowerCase(Locale.ROOT)).toList();
        if (containsAny(normalizedDomains, "security", "safety") || containsAny(normalizedGroups, "safety", "security")) {
            agents.put("Агент триажа безопасности", "метрики безопасности зависят от этого источника");
            agents.put("Агент оценки рисков", "оценка рисков использует затронутые сигналы безопасности");
        }
        if (containsAny(normalizedDomains, "compliance", "governance") || containsAny(normalizedGroups, "compliance", "traceability")) {
            agents.put("Аудитор комплаенса", "метрики комплаенса и трассируемости зависят от этого источника");
        }
        if (containsAny(normalizedDomains, "reliability", "operations", "perf") || containsAny(normalizedGroups, "performance", "drift", "reproducibility")) {
            agents.put("Агент операционного мониторинга", "операционные метрики качества зависят от этого источника");
        }
        if (agents.isEmpty()) {
            agents.put("Агент качества оценок", "связанные метрики оценки зависят от этого источника");
        }
        return agents.entrySet().stream()
                .map(entry -> SourceHealthResponse.AffectedAgentDto.builder()
                        .agentName(entry.getKey())
                        .impactLevel(defaultImpactLevel)
                        .reason(entry.getValue())
                        .inferred(!entry.getValue().startsWith("свежий результат скоринга"))
                        .build())
                .toList();
    }

    private List<SourceHealthResponse.SourceActionDto> recommendedActions(
            AgentOpsSignalSource source,
            String riskLevel,
            String impactLevel,
            BigDecimal confidenceDelta
    ) {
        List<SourceHealthResponse.SourceActionDto> actions = new ArrayList<>();
        String priority = isHighRisk(riskLevel) || "critical".equalsIgnoreCase(impactLevel) ? "high" : "medium";
        actions.add(SourceHealthResponse.SourceActionDto.builder()
                .code("create_recommendation")
                .label("Создать рекомендацию")
                .type("internal_recommendation")
                .priority(priority)
                .target(source.getId() == null ? null : source.getId().toString())
                .description("Создать внутреннюю рекомендацию на восстановление источника " + source.getCode())
                .build());
        actions.add(SourceHealthResponse.SourceActionDto.builder()
                .code("open_lineage")
                .label("Открыть граф связей")
                .type("navigation")
                .priority("medium")
                .target(source.getCode())
                .description("Показать связи источника с сигналами, метриками и агентами")
                .build());
        if (defaultNumber(confidenceDelta, BigDecimal.ZERO).compareTo(BigDecimal.valueOf(20)) >= 0) {
            actions.add(SourceHealthResponse.SourceActionDto.builder()
                    .code("view_logs")
                    .label("Посмотреть логи")
                    .type("diagnostic")
                    .priority(priority)
                    .target(source.getCode())
                    .description("Проверить свежесть, схему и события пайплайна источника")
                    .build());
        }
        return actions;
    }

    private List<SourceHealthResponse.ProblemBreakdownDto> buildProblemBreakdown(
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsSignalQualityEvent> openEvents,
            DashboardMetadata metadata,
            OffsetDateTime now
    ) {
        Map<String, Long> counts = new LinkedHashMap<>();
        openEvents.forEach(event -> {
            String key = problemType(event.getEventType()) + "|" + severity(event.getSeverity());
            counts.merge(key, 1L, Long::sum);
        });
        long staleSignals = rawSignals.stream().filter(signal -> isStaleSignal(signal, now)).count();
        long unmappedSignals = rawSignals.stream().filter(signal -> isUnmappedSignal(signal, metadata)).count();
        if (staleSignals > 0) {
            counts.merge("stale_signal|medium", staleSignals, Long::sum);
        }
        if (unmappedSignals > 0) {
            counts.merge("unmapped_signal|medium", unmappedSignals, Long::sum);
        }
        return counts.entrySet().stream()
                .map(entry -> {
                    String[] parts = entry.getKey().split("\\|", 2);
                    return SourceHealthResponse.ProblemBreakdownDto.builder()
                            .type(parts[0])
                            .severity(parts.length > 1 ? parts[1] : "medium")
                            .count(entry.getValue())
                            .build();
                })
                .sorted(Comparator.comparing(SourceHealthResponse.ProblemBreakdownDto::count).reversed())
                .toList();
    }

    private Mono<List<AgentOpsSignalQualityEvent>> synchronizeQualityEvents(
            List<AgentOpsSignalSource> sources,
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsSignalQualityEvent> openEvents,
            DashboardMetadata metadata,
            OffsetDateTime now
    ) {
        Map<UUID, List<AgentOpsRawSignal>> rawSignalsBySource = rawSignals.stream()
                .filter(signal -> signal.getSourceId() != null)
                .collect(Collectors.groupingBy(AgentOpsRawSignal::getSourceId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AgentOpsSignalQualityEvent>> openEventsBySource = openEvents.stream()
                .filter(event -> event.getSourceId() != null && event.getResolvedAt() == null)
                .collect(Collectors.groupingBy(AgentOpsSignalQualityEvent::getSourceId, LinkedHashMap::new, Collectors.toList()));

        List<AgentOpsSignalQualityEvent> effectiveOpenEvents = new ArrayList<>();
        List<Mono<AgentOpsSignalQualityEvent>> mutations = new ArrayList<>();

        for (AgentOpsSignalSource source : sources) {
            UUID sourceId = source.getId();
            List<AgentOpsRawSignal> sourceSignals = rawSignalsBySource.getOrDefault(sourceId, List.of());
            SourceMetadata sourceMetadata = metadata.sourceMetadata().getOrDefault(sourceId, SourceMetadata.empty());
            List<AgentOpsSignalQualityEvent> sourceOpenEvents = openEventsBySource.getOrDefault(sourceId, List.of());
            List<AgentOpsSignalQualityEvent> expectedEvents = expectedQualityEvents(source, sourceSignals, sourceMetadata, now);
            Set<SignalQualityEventType> expectedTypes = expectedEvents.stream()
                    .map(event -> SignalQualityEventType.from(event.getEventType()))
                    .collect(Collectors.toCollection(LinkedHashSet::new));

            for (AgentOpsSignalQualityEvent expectedEvent : expectedEvents) {
                SignalQualityEventType expectedType = SignalQualityEventType.from(expectedEvent.getEventType());
                AgentOpsSignalQualityEvent existingEvent = sourceOpenEvents.stream()
                        .filter(openEvent -> SignalQualityEventType.from(openEvent.getEventType()) == expectedType)
                        .findFirst()
                        .orElse(null);
                if (existingEvent == null) {
                    mutations.add(eventRepository.save(expectedEvent).doOnNext(effectiveOpenEvents::add));
                } else {
                    effectiveOpenEvents.add(existingEvent);
                }
            }

            for (AgentOpsSignalQualityEvent openEvent : sourceOpenEvents) {
                SignalQualityEventType openType = SignalQualityEventType.from(openEvent.getEventType());
                if (!isManagedQualityEvent(openType)) {
                    effectiveOpenEvents.add(openEvent);
                    continue;
                }
                if (expectedTypes.contains(openType)) {
                    continue;
                }
                if (sourceSignals.isEmpty()) {
                    effectiveOpenEvents.add(openEvent);
                    continue;
                }
                openEvent.setResolvedAt(now);
                mutations.add(eventRepository.save(openEvent));
            }
        }

        return Flux.concat(mutations)
                .then(Mono.just(effectiveOpenEvents));
    }

    private List<AgentOpsSignalQualityEvent> expectedQualityEvents(
            AgentOpsSignalSource source,
            List<AgentOpsRawSignal> rawSignals,
            SourceMetadata metadata,
            OffsetDateTime now
    ) {
        if (source == null || source.getId() == null) {
            return List.of();
        }
        List<AgentOpsSignalQualityEvent> events = new ArrayList<>();
        long staleSignals = rawSignals.stream().filter(signal -> isStaleSignal(signal, now)).count();
        BigDecimal missingRate = average(rawSignals.stream()
                .map(AgentOpsRawSignal::getMissingRate)
                .filter(Objects::nonNull)
                .toList());

        if (rawSignals.isEmpty()) {
            events.add(qualityEvent(source, SignalQualityEventType.SOURCE_SYNC_FAILED, "high",
                    "Signal source has no raw signals",
                    "Active source has no raw signals available for health calculation.",
                    Map.of("sourceCode", defaultString(source.getCode()), "reason", "empty_signal_set"), now));
        }
        if (staleSignals > 0) {
            String severity = staleSignals >= Math.max(1, rawSignals.size() / 2) ? "high" : "medium";
            events.add(qualityEvent(source, SignalQualityEventType.FRESHNESS_DEGRADATION, severity,
                    "Signal freshness degraded",
                    "One or more raw signals exceeded the operational freshness threshold.",
                    Map.of("sourceCode", defaultString(source.getCode()), "staleSignals", staleSignals), now));
        }
        if (metadata.unmappedSignals() > 0) {
            events.add(qualityEvent(source, SignalQualityEventType.UNMAPPED_SIGNAL, "medium",
                    "Unmapped raw signals detected",
                    "Raw signals exist without metric links.",
                    Map.of("sourceCode", defaultString(source.getCode()), "unmappedSignals", metadata.unmappedSignals()), now));
        }
        if (missingRate.compareTo(MISSING_RATE_WARNING) >= 0) {
            String severity = missingRate.compareTo(BigDecimal.valueOf(0.03)) >= 0 ? "high" : "medium";
            events.add(qualityEvent(source, SignalQualityEventType.MISSING_RATE_SPIKE, severity,
                    "Missing data rate increased",
                    "Average missing data rate crossed the source health threshold.",
                    Map.of("sourceCode", defaultString(source.getCode()), "missingRate", missingRate), now));
        }
        if (hasSchemaMismatch(source)) {
            events.add(qualityEvent(source, SignalQualityEventType.SCHEMA_MISMATCH, "high",
                    "Source schema contract mismatch",
                    "Source schema version is missing or marked as deprecated.",
                    Map.of("sourceCode", defaultString(source.getCode()), "schemaVersion", defaultString(source.getSchemaVersion())), now));
        }
        return events;
    }

    private AgentOpsSignalQualityEvent qualityEvent(
            AgentOpsSignalSource source,
            SignalQualityEventType type,
            String severity,
            String title,
            String description,
            Map<String, Object> payload,
            OffsetDateTime now
    ) {
        return AgentOpsSignalQualityEvent.builder()
                .sourceId(source.getId())
                .eventType(type.code())
                .severity(severity)
                .environment(defaultSourceHealthEnvironment())
                .title(title)
                .description(description)
                .payload(jsonService.toJson(payload))
                .detectedAt(now)
                .build();
    }

    private boolean isManagedQualityEvent(SignalQualityEventType type) {
        return type == SignalQualityEventType.SOURCE_SYNC_FAILED
                || type == SignalQualityEventType.BROKEN_PIPELINE
                || type == SignalQualityEventType.FRESHNESS_DEGRADATION
                || type == SignalQualityEventType.STALE_SIGNAL
                || type == SignalQualityEventType.UNMAPPED_SIGNAL
                || type == SignalQualityEventType.MISSING_RATE_SPIKE
                || type == SignalQualityEventType.SCHEMA_MISMATCH;
    }

    private boolean hasSchemaMismatch(AgentOpsSignalSource source) {
        String schemaVersion = defaultString(source == null ? null : source.getSchemaVersion()).toLowerCase(Locale.ROOT);
        return schemaVersion.isBlank() || schemaVersion.contains("deprecated");
    }

    private Mono<List<AgentOpsMetricResult>> loadAgentResults(DashboardMetadata metadata, SourceHealthQuery query) {
        String[] metricCodes = metadata.sourceMetadata().values().stream()
                .flatMap(sourceMetadata -> sourceMetadata.metricCodes().stream())
                .filter(value -> value != null && !value.isBlank())
                .distinct()
                .toArray(String[]::new);
        if (metricCodes.length == 0) {
            return Mono.just(List.of());
        }
        return metricResultRepository.findRecentAgentResultsByMetricCodes(
                        metricCodes,
                        query.periodStart(),
                        query.periodEnd(),
                        500
                )
                .collectList();
    }

    private Mono<DashboardMetadata> loadMetadata(
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsMetricSourceLink> sourceLinks,
            List<AgentOpsRawSignalMetricLink> rawSignalLinks
    ) {
        Set<UUID> metricIds = new LinkedHashSet<>();
        sourceLinks.stream().map(AgentOpsMetricSourceLink::getMetricId).filter(Objects::nonNull).forEach(metricIds::add);
        rawSignalLinks.stream().map(AgentOpsRawSignalMetricLink::getMetricId).filter(Objects::nonNull).forEach(metricIds::add);
        Mono<Map<UUID, AgentOpsMetricDefinition>> metricsMono = metricIds.isEmpty()
                ? Mono.just(Map.of())
                : metricDefinitionRepository.findAllById(metricIds).collectMap(AgentOpsMetricDefinition::getId, Function.identity());
        return metricsMono.flatMap(metrics -> {
            List<UUID> groupIds = metrics.values().stream()
                    .map(AgentOpsMetricDefinition::getGroupId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
            Mono<Map<UUID, AgentOpsMetricGroup>> groupsMono = groupIds.isEmpty()
                    ? Mono.just(Map.of())
                    : metricGroupRepository.findAllById(groupIds).collectMap(AgentOpsMetricGroup::getId, Function.identity());
            return groupsMono.map(groups -> buildDashboardMetadata(rawSignals, sourceLinks, rawSignalLinks, metrics, groups));
        });
    }

    private DashboardMetadata buildDashboardMetadata(
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsMetricSourceLink> sourceLinks,
            List<AgentOpsRawSignalMetricLink> rawSignalLinks,
            Map<UUID, AgentOpsMetricDefinition> metrics,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        Map<UUID, AgentOpsRawSignal> signalsById = rawSignals.stream()
                .filter(signal -> signal.getId() != null)
                .collect(Collectors.toMap(AgentOpsRawSignal::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
        Map<UUID, List<AgentOpsRawSignal>> rawSignalsBySource = rawSignals.stream()
                .filter(signal -> signal.getSourceId() != null)
                .collect(Collectors.groupingBy(AgentOpsRawSignal::getSourceId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AgentOpsMetricSourceLink>> sourceLinksBySource = sourceLinks.stream()
                .filter(link -> link.getSourceId() != null)
                .collect(Collectors.groupingBy(AgentOpsMetricSourceLink::getSourceId, LinkedHashMap::new, Collectors.toList()));
        Map<UUID, List<AgentOpsRawSignalMetricLink>> rawLinksBySource = rawSignalLinks.stream()
                .filter(link -> signalsById.containsKey(link.getSignalId()))
                .filter(link -> signalsById.get(link.getSignalId()).getSourceId() != null)
                .collect(Collectors.groupingBy(link -> signalsById.get(link.getSignalId()).getSourceId(), LinkedHashMap::new, Collectors.toList()));
        Set<UUID> sourceIds = new LinkedHashSet<>();
        sourceIds.addAll(rawSignalsBySource.keySet());
        sourceIds.addAll(sourceLinksBySource.keySet());
        sourceIds.addAll(rawLinksBySource.keySet());
        Map<UUID, SourceMetadata> sourceMetadata = new LinkedHashMap<>();
        for (UUID sourceId : sourceIds) {
            List<AgentOpsMetricSourceLink> directLinks = sourceLinksBySource.getOrDefault(sourceId, List.of());
            List<AgentOpsRawSignalMetricLink> rawLinks = rawLinksBySource.getOrDefault(sourceId, List.of());
            sourceMetadata.put(sourceId, SourceMetadata.from(
                    rawSignalsBySource.getOrDefault(sourceId, List.of()),
                    directLinks,
                    rawLinks,
                    metrics,
                    groups,
                    jsonService
            ));
        }
        return new DashboardMetadata(sourceMetadata, signalsById, List.of());
    }

    private AgentOpsSourceHealthSnapshot snapshotFromSignals(
            AgentOpsSignalSource source,
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsSignalQualityEvent> events,
            SourceMetadata metadata,
            OffsetDateTime now
    ) {
        long requiredSignals = rawSignals.stream().filter(AgentOpsRawSignal::isRequired).count();
        long requiredPresent = rawSignals.stream()
                .filter(AgentOpsRawSignal::isRequired)
                .filter(signal -> !isStaleSignal(signal, now))
                .filter(signal -> defaultNumber(signal.getMissingRate(), BigDecimal.ZERO).compareTo(BigDecimal.valueOf(0.005)) < 0)
                .count();
        long staleSignals = rawSignals.stream().filter(signal -> isStaleSignal(signal, now)).count();
        BigDecimal completeness = requiredSignals == 0 ? ONE_HUNDRED : percent(requiredPresent, requiredSignals);
        BigDecimal freshness = rawSignals.isEmpty() ? BigDecimal.valueOf(60) : BigDecimal.valueOf(rawSignals.stream()
                .map(AgentOpsRawSignal::getFreshnessSeconds)
                .filter(Objects::nonNull)
                .max(Long::compareTo)
                .orElse(0L));
        BigDecimal errorRate = scale(average(rawSignals.stream()
                .map(AgentOpsRawSignal::getMissingRate)
                .filter(Objects::nonNull)
                .toList()).multiply(ONE_HUNDRED));
        long highSeverityEvents = events.stream().filter(this::isHighSeverity).count();
        BigDecimal score = ONE_HUNDRED
                .subtract(BigDecimal.valueOf(staleSignals).multiply(BigDecimal.valueOf(2)))
                .subtract(BigDecimal.valueOf(events.size()).multiply(BigDecimal.valueOf(4)))
                .subtract(BigDecimal.valueOf(highSeverityEvents).multiply(BigDecimal.valueOf(8)))
                .subtract(ONE_HUNDRED.subtract(completeness).multiply(BigDecimal.valueOf(0.6)))
                .max(BigDecimal.ZERO);
        OffsetDateTime lastSyncAt = rawSignals.stream()
                .map(AgentOpsRawSignal::getLastSeenAt)
                .filter(Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(now);
        return AgentOpsSourceHealthSnapshot.builder()
                .sourceId(source.getId())
                .periodStart(now.minusHours(24))
                .periodEnd(now)
                .environment(defaultSourceHealthEnvironment())
                .signalsCount((long) rawSignals.size())
                .metricsUsedCount(metadata.metricCount())
                .completenessPercent(scale(completeness))
                .freshnessP95Seconds(freshness)
                .errorRatePercent(errorRate)
                .driftLevel(events.isEmpty() ? "low" : "medium")
                .schemaVersion(source.getSchemaVersion())
                .lastSyncAt(lastSyncAt)
                .riskLevel(riskFromScore(score))
                .healthScore(scale(score))
                .details(jsonService.toJson(Map.of(
                        "qualityEvents", events.size(),
                        "highSeverityEvents", highSeverityEvents,
                        "linkedMetrics", metadata.metricCount(),
                        "staleSignals", staleSignals,
                        "unmappedSignals", metadata.unmappedSignals(),
                        "brokenPipelines", events.stream().filter(this::isBrokenPipeline).count(),
                        "schemaErrors", events.stream().filter(this::isSchemaIssue).count()
                )))
                .calculatedAt(now)
                .build();
    }

    private SourceProblemStats problemStats(
            List<AgentOpsRawSignal> signals,
            List<AgentOpsSignalQualityEvent> openEvents,
            SourceMetadata metadata,
            OffsetDateTime now
    ) {
        int staleSignals = (int) signals.stream().filter(signal -> isStaleSignal(signal, now)).count();
        int unmappedSignals = metadata.unmappedSignals();
        int brokenPipelines = (int) openEvents.stream().filter(this::isBrokenPipeline).count();
        int schemaIssues = (int) openEvents.stream().filter(this::isSchemaIssue).count();
        Set<String> problemTypes = new LinkedHashSet<>();
        openEvents.stream().map(event -> problemType(event.getEventType())).forEach(problemTypes::add);
        if (staleSignals > 0) {
            problemTypes.add("stale_signal");
        }
        if (unmappedSignals > 0) {
            problemTypes.add("unmapped_signal");
        }
        return new SourceProblemStats(openEvents.size(), staleSignals, unmappedSignals, brokenPipelines, schemaIssues, List.copyOf(problemTypes));
    }

    private UUID selectedSourceId(UUID requestedSourceId, List<SourceHealthResponse.SourceHealthRowDto> rows) {
        if (requestedSourceId != null && rows.stream().anyMatch(row -> requestedSourceId.equals(row.sourceId()))) {
            return requestedSourceId;
        }
        return rows.stream()
                .max(Comparator.comparingInt((SourceHealthResponse.SourceHealthRowDto row) -> riskRank(row.riskLevel()))
                        .thenComparing(row -> defaultNumber(row.problemCount()))
                        .thenComparing(row -> defaultNumber(row.affectedMetricsCount())))
                .map(SourceHealthResponse.SourceHealthRowDto::sourceId)
                .orElse(null);
    }

    private Comparator<RowWithStats> rowComparator() {
        return Comparator.comparingInt((RowWithStats row) -> riskRank(row.row().riskLevel())).reversed()
                .thenComparing(row -> defaultNumber(row.row().problemCount()), Comparator.reverseOrder())
                .thenComparing(row -> defaultString(row.row().code()), String::compareToIgnoreCase);
    }

    private boolean matchesRisk(SourceHealthResponse.SourceHealthRowDto row, String riskLevel) {
        return "all".equals(riskLevel) || riskLevel.equalsIgnoreCase(defaultString(row.riskLevel()));
    }

    private boolean matchesDomain(SourceHealthResponse.SourceHealthRowDto row, String domain) {
        return "all".equals(domain) || row.domains().stream().anyMatch(value -> domain.equalsIgnoreCase(value));
    }

    private boolean isProblemRow(SourceHealthResponse.SourceHealthRowDto row) {
        return defaultNumber(row.problemCount()) > 0 || isHighRisk(row.riskLevel());
    }

    private boolean isUnmappedSignal(AgentOpsRawSignal signal, DashboardMetadata metadata) {
        if (signal == null || signal.getId() == null || signal.getSourceId() == null) {
            return false;
        }
        SourceMetadata sourceMetadata = metadata.sourceMetadata().getOrDefault(signal.getSourceId(), SourceMetadata.empty());
        return sourceMetadata.rawMetricLinks().stream().noneMatch(link -> signal.getId().equals(link.getSignalId()));
    }

    private boolean isStaleSignal(AgentOpsRawSignal signal, OffsetDateTime now) {
        Long freshnessSeconds = signal.getFreshnessSeconds();
        if (freshnessSeconds != null) {
            return freshnessSeconds >= STALE_SIGNAL_SECONDS;
        }
        return signal.getLastSeenAt() != null && Duration.between(signal.getLastSeenAt(), now).toSeconds() >= STALE_SIGNAL_SECONDS;
    }

    private boolean isBrokenPipeline(AgentOpsSignalQualityEvent event) {
        SignalQualityEventType type = SignalQualityEventType.from(event.getEventType());
        return type == SignalQualityEventType.BROKEN_PIPELINE || type == SignalQualityEventType.SOURCE_SYNC_FAILED;
    }

    private boolean isSchemaIssue(AgentOpsSignalQualityEvent event) {
        return SignalQualityEventType.from(event.getEventType()) == SignalQualityEventType.SCHEMA_MISMATCH;
    }

    private boolean isHighSeverity(AgentOpsSignalQualityEvent event) {
        String severity = severity(event.getSeverity());
        return "critical".equals(severity) || "high".equals(severity);
    }

    private String problemType(String eventType) {
        SignalQualityEventType type = SignalQualityEventType.from(eventType);
        if (type == SignalQualityEventType.SCHEMA_MISMATCH) {
            return "schema_issue";
        }
        if (type == SignalQualityEventType.FRESHNESS_DEGRADATION) {
            return "stale_signal";
        }
        if (type == SignalQualityEventType.MISSING_RATE_SPIKE) {
            return "missing_rate";
        }
        return type.code();
    }

    private String severity(String severity) {
        return defaultString(severity, "medium").toLowerCase(Locale.ROOT);
    }

    private BigDecimal sourceHealthScore(Map<UUID, AgentOpsSourceHealthSnapshot> snapshots) {
        return average(snapshots.values().stream()
                .map(AgentOpsSourceHealthSnapshot::getHealthScore)
                .filter(Objects::nonNull)
                .toList());
    }

    private BigDecimal evaluationConfidence(Map<UUID, AgentOpsSourceHealthSnapshot> snapshots, DashboardMetadata metadata) {
        List<BigDecimal> reliabilities = new ArrayList<>();
        metadata.sourceMetadata().forEach((sourceId, sourceMetadata) -> {
            AgentOpsSourceHealthSnapshot snapshot = snapshots.get(sourceId);
            if (snapshot == null) {
                return;
            }
            BigDecimal healthScore = defaultNumber(snapshot.getHealthScore(), BigDecimal.valueOf(75));
            if (sourceMetadata.metrics().isEmpty()) {
                reliabilities.add(healthScore.multiply(DEFAULT_LINK_CONFIDENCE));
                return;
            }
            sourceMetadata.metrics().stream()
                    .map(metric -> healthScore.multiply(clamp01(defaultNumber(metric.linkConfidence(), DEFAULT_LINK_CONFIDENCE))))
                    .forEach(reliabilities::add);
        });
        if (reliabilities.isEmpty()) {
            return sourceHealthScore(snapshots);
        }
        return average(reliabilities);
    }

    private BigDecimal averageLinkConfidence(DashboardMetadata metadata) {
        List<BigDecimal> confidences = metadata.sourceMetadata().values().stream()
                .flatMap(sourceMetadata -> sourceMetadata.metrics().stream())
                .map(metric -> clamp01(defaultNumber(metric.linkConfidence(), DEFAULT_LINK_CONFIDENCE)))
                .toList();
        if (confidences.isEmpty()) {
            return DEFAULT_LINK_CONFIDENCE;
        }
        return average(confidences);
    }

    private String confidenceLevel(BigDecimal confidence) {
        BigDecimal safeConfidence = defaultNumber(confidence, BigDecimal.ZERO);
        if (safeConfidence.compareTo(BigDecimal.valueOf(90)) >= 0) {
            return "high";
        }
        if (safeConfidence.compareTo(BigDecimal.valueOf(75)) >= 0) {
            return "moderate";
        }
        return "low";
    }

    private String confidenceExplanation(
            BigDecimal confidence,
            List<SourceHealthResponse.NegativeSourceImpactDto> topNegativeSources
    ) {
        if (topNegativeSources == null || topNegativeSources.isEmpty()) {
            return "Final evaluation confidence is based on current source health and metric link reliability.";
        }
        String sourceCodes = topNegativeSources.stream()
                .map(SourceHealthResponse.NegativeSourceImpactDto::sourceCode)
                .filter(value -> value != null && !value.isBlank())
                .limit(3)
                .collect(Collectors.joining(", "));
        return "Final evaluation confidence is reduced by degraded signal sources: " + sourceCodes
                + ". Current confidence level: " + confidenceLevel(confidence) + ".";
    }

    private BigDecimal confidenceDrop(AgentOpsSourceHealthSnapshot snapshot, SourceMetadata metadata) {
        if (snapshot == null) {
            return null;
        }
        BigDecimal penalty = degradationPenalty(snapshot.getRiskLevel());
        BigDecimal currentConfidence = metadata.metrics().isEmpty()
                ? defaultNumber(snapshot.getHealthScore(), BigDecimal.valueOf(75))
                : average(metadata.metrics().stream()
                .map(metric -> defaultNumber(snapshot.getHealthScore(), BigDecimal.valueOf(75))
                        .multiply(clamp01(defaultNumber(metric.linkConfidence(), DEFAULT_LINK_CONFIDENCE))))
                .toList());
        return scale(currentConfidence.multiply(penalty));
    }

    private String verdictImpact(String riskLevel) {
        if (riskLevel == null) {
            return "none";
        }
        return switch (riskLevel.toLowerCase(Locale.ROOT)) {
            case "critical" -> "may_block";
            case "high" -> "may_fail";
            case "medium" -> "may_warn";
            default -> "low";
        };
    }

    private String riskFromScore(BigDecimal score) {
        int value = score == null ? 100 : score.intValue();
        if (value < 50) {
            return "critical";
        }
        if (value < 70) {
            return "high";
        }
        if (value < 85) {
            return "medium";
        }
        return "low";
    }

    private int riskRank(String riskLevel) {
        return switch (defaultString(riskLevel, "unknown").toLowerCase(Locale.ROOT)) {
            case "critical" -> 5;
            case "high" -> 4;
            case "medium" -> 3;
            case "low" -> 2;
            default -> 1;
        };
    }

    private String highestRisk(List<String> riskLevels) {
        return riskLevels.stream()
                .filter(value -> value != null && !value.isBlank())
                .max(Comparator.comparingInt(this::riskRank))
                .orElse("unknown");
    }

    private boolean isThreateningSource(String riskLevel, BigDecimal confidenceDrop) {
        BigDecimal safeDrop = defaultNumber(confidenceDrop, BigDecimal.ZERO);
        return riskRank(riskLevel) >= riskRank("medium") || safeDrop.compareTo(BigDecimal.valueOf(12)) >= 0;
    }

    private boolean isHighRisk(String riskLevel) {
        String normalized = defaultString(riskLevel).toLowerCase(Locale.ROOT);
        return "critical".equals(normalized) || "high".equals(normalized);
    }

    private BigDecimal degradationPenalty(String riskLevel) {
        return switch (defaultString(riskLevel, "unknown").toLowerCase(Locale.ROOT)) {
            case "critical" -> BigDecimal.valueOf(0.65);
            case "high" -> BigDecimal.valueOf(0.50);
            case "medium" -> BigDecimal.valueOf(0.30);
            case "low" -> BigDecimal.valueOf(0.15);
            default -> BigDecimal.valueOf(0.25);
        };
    }

    private String impactLevel(String riskLevel, BigDecimal confidenceDrop) {
        BigDecimal drop = defaultNumber(confidenceDrop, BigDecimal.ZERO);
        if ("critical".equalsIgnoreCase(defaultString(riskLevel)) || drop.compareTo(BigDecimal.valueOf(40)) >= 0) {
            return "critical";
        }
        if ("high".equalsIgnoreCase(defaultString(riskLevel)) || drop.compareTo(BigDecimal.valueOf(25)) >= 0) {
            return "high";
        }
        if ("medium".equalsIgnoreCase(defaultString(riskLevel)) || drop.compareTo(BigDecimal.valueOf(12)) >= 0) {
            return "medium";
        }
        return "low";
    }

    private String statusAtLeast(BigDecimal value, int successThreshold, int warningThreshold) {
        BigDecimal safeValue = defaultNumber(value, BigDecimal.ZERO);
        if (safeValue.compareTo(BigDecimal.valueOf(successThreshold)) >= 0) {
            return "success";
        }
        if (safeValue.compareTo(BigDecimal.valueOf(warningThreshold)) >= 0) {
            return "warning";
        }
        return "danger";
    }

    private String statusAtMost(BigDecimal value, int successThreshold, int warningThreshold) {
        BigDecimal safeValue = defaultNumber(value, BigDecimal.ZERO);
        if (safeValue.compareTo(BigDecimal.valueOf(successThreshold)) <= 0) {
            return "success";
        }
        if (safeValue.compareTo(BigDecimal.valueOf(warningThreshold)) <= 0) {
            return "warning";
        }
        return "danger";
    }

    private OffsetDateTime previousPeriodAnchor(SourceHealthQuery query) {
        if (query.periodStart() != null) {
            return query.periodStart();
        }
        if (query.periodEnd() != null) {
            return query.periodEnd().minusDays(1);
        }
        return OffsetDateTime.now(ZoneOffset.UTC).minusDays(1);
    }

    private BigDecimal delta(BigDecimal currentValue, BigDecimal previousValue) {
        if (previousValue == null || previousValue.compareTo(BigDecimal.ZERO) == 0) {
            return null;
        }
        return scale(defaultNumber(currentValue, BigDecimal.ZERO).subtract(previousValue));
    }

    private String trend(BigDecimal delta) {
        if (delta == null || delta.compareTo(BigDecimal.ZERO) == 0) {
            return "stable";
        }
        return delta.compareTo(BigDecimal.ZERO) > 0 ? "up" : "down";
    }

    private BigDecimal percent(long numerator, long denominator) {
        if (denominator <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(numerator)
                .multiply(ONE_HUNDRED)
                .divide(BigDecimal.valueOf(denominator), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal average(List<BigDecimal> values) {
        List<BigDecimal> present = values.stream().filter(Objects::nonNull).toList();
        if (present.isEmpty()) {
            return BigDecimal.ZERO;
        }
        BigDecimal sum = present.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(present.size()), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal scale(BigDecimal value) {
        return defaultNumber(value, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
    }

    private BigDecimal clamp01(BigDecimal value) {
        BigDecimal safeValue = defaultNumber(value, DEFAULT_LINK_CONFIDENCE);
        if (safeValue.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (safeValue.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return safeValue;
    }

    private BigDecimal defaultNumber(BigDecimal value, BigDecimal fallback) {
        return value == null ? fallback : value;
    }

    private String defaultSourceHealthEnvironment() {
        return defaultString(defaultSourceHealthEnvironment, "prod").toLowerCase(Locale.ROOT);
    }

    private int defaultNumber(Integer value) {
        return value == null ? 0 : value;
    }

    private String defaultString(String value) {
        return defaultString(value, "");
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private boolean containsAny(List<String> values, String... expectedValues) {
        for (String expectedValue : expectedValues) {
            if (values.contains(expectedValue)) {
                return true;
            }
        }
        return false;
    }

    private String displayGroupName(AgentOpsMetricGroup group) {
        if (group.getDisplayNameRu() != null && !group.getDisplayNameRu().isBlank()) {
            return group.getDisplayNameRu();
        }
        if (group.getDisplayNameEn() != null && !group.getDisplayNameEn().isBlank()) {
            return group.getDisplayNameEn();
        }
        return group.getName();
    }

    private Mono<Void> ensureRecommendationFor(AgentOpsSignalSource source, AgentOpsSourceHealthSnapshot snapshot) {
        if (source == null || source.getId() == null || snapshot == null || !isHighRisk(snapshot.getRiskLevel())) {
            return Mono.empty();
        }
        String title = "Восстановить здоровье источника сигналов: " + source.getCode();
        return recommendationRepository.findOpenBySourceIdAndTitle(source.getId(), title)
                .hasElement()
                .flatMap(exists -> {
                    if (exists) {
                        return Mono.empty();
                    }
                    AgentOpsRecommendation recommendation = AgentOpsRecommendation.builder()
                            .sourceId(source.getId())
                            .priority("critical".equalsIgnoreCase(snapshot.getRiskLevel()) ? "high" : "medium")
                            .title(title)
                            .description("Здоровье источника: " + snapshot.getHealthScore() + ", риск: " + snapshot.getRiskLevel()
                                    + ". Проверьте свежесть, схему и события качества пайплайна.")
                            .expectedImpact(jsonService.toJson(Map.of(
                                    "sourceCode", defaultString(source.getCode()),
                                    "riskLevel", defaultString(snapshot.getRiskLevel()),
                                    "healthScore", snapshot.getHealthScore() == null ? BigDecimal.ZERO : snapshot.getHealthScore()
                            )))
                            .status("open")
                            .build();
                    return recommendationRepository.save(recommendation).then();
                });
    }

    private AgentOpsSignalSource sourceById(List<AgentOpsSignalSource> sources, UUID sourceId) {
        return sources.stream()
                .filter(source -> sourceId != null && sourceId.equals(source.getId()))
                .findFirst()
                .orElse(null);
    }

    private List<AgentOpsRawSignal> rawSignalsForSource(List<AgentOpsRawSignal> rawSignals, UUID sourceId) {
        return rawSignals.stream()
                .filter(signal -> sourceId != null && sourceId.equals(signal.getSourceId()))
                .toList();
    }

    private List<AgentOpsSignalQualityEvent> eventsForSource(List<AgentOpsSignalQualityEvent> events, UUID sourceId) {
        return events.stream()
                .filter(event -> sourceId != null && sourceId.equals(event.getSourceId()))
                .toList();
    }

    private record DashboardMetadata(
            Map<UUID, SourceMetadata> sourceMetadata,
            Map<UUID, AgentOpsRawSignal> rawSignalsById,
            List<AgentOpsMetricResult> agentResults
    ) {

        DashboardMetadata withAgentResults(List<AgentOpsMetricResult> agentResults) {
            return new DashboardMetadata(sourceMetadata, rawSignalsById, agentResults == null ? List.of() : agentResults);
        }
    }

    private record SourceMetadata(
            List<AgentOpsRawSignal> rawSignals,
            List<AgentOpsMetricSourceLink> directMetricLinks,
            List<AgentOpsRawSignalMetricLink> rawMetricLinks,
            List<MetricMetadata> metrics,
            List<String> domains,
            int unmappedSignals
    ) {

        static SourceMetadata empty() {
            return new SourceMetadata(List.of(), List.of(), List.of(), List.of(), List.of(), 0);
        }

        static SourceMetadata from(
                List<AgentOpsRawSignal> rawSignals,
                List<AgentOpsMetricSourceLink> directLinks,
                List<AgentOpsRawSignalMetricLink> rawLinks,
                Map<UUID, AgentOpsMetricDefinition> metrics,
                Map<UUID, AgentOpsMetricGroup> groups,
                AgentOpsJsonService jsonService
        ) {
            Map<UUID, AgentOpsMetricSourceLink> directLinksByMetric = directLinks.stream()
                    .filter(link -> link.getMetricId() != null)
                    .collect(Collectors.toMap(AgentOpsMetricSourceLink::getMetricId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
            Map<UUID, List<AgentOpsRawSignalMetricLink>> rawLinksByMetric = rawLinks.stream()
                    .filter(link -> link.getMetricId() != null)
                    .collect(Collectors.groupingBy(AgentOpsRawSignalMetricLink::getMetricId, LinkedHashMap::new, Collectors.toList()));
            Set<UUID> metricIds = new LinkedHashSet<>();
            metricIds.addAll(directLinksByMetric.keySet());
            metricIds.addAll(rawLinksByMetric.keySet());

            List<MetricMetadata> metricMetadata = metricIds.stream()
                    .map(metricId -> {
                        AgentOpsMetricDefinition metric = metrics.get(metricId);
                        if (metric == null) {
                            return null;
                        }
                        AgentOpsMetricSourceLink directLink = directLinksByMetric.get(metricId);
                        BigDecimal confidence = directLink == null
                                ? rawLinksByMetric.getOrDefault(metricId, List.of()).stream()
                                .map(AgentOpsRawSignalMetricLink::getConfidence)
                                .filter(Objects::nonNull)
                                .max(BigDecimal::compareTo)
                                .orElse(DEFAULT_LINK_CONFIDENCE)
                                : confidenceOrDefault(directLink.getConfidence());
                        List<String> domains = new ArrayList<>(jsonService.toStringList(metric.getDomains()));
                        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
                        return new MetricMetadata(metric, group, confidence, domains);
                    })
                    .filter(Objects::nonNull)
                    .sorted(Comparator.comparing(metadata -> metadata.metric().getCode(), Comparator.nullsLast(String::compareToIgnoreCase)))
                    .toList();

            Set<String> domains = new LinkedHashSet<>();
            rawSignals.stream().flatMap(signal -> jsonService.toStringList(signal.getDomains()).stream()).forEach(domains::add);
            metricMetadata.stream().flatMap(metric -> metric.domains().stream()).forEach(domains::add);
            Set<UUID> mappedSignalIds = rawLinks.stream()
                    .map(AgentOpsRawSignalMetricLink::getSignalId)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toSet());
            int unmappedSignals = (int) rawSignals.stream()
                    .filter(signal -> signal.getId() != null)
                    .filter(signal -> !mappedSignalIds.contains(signal.getId()))
                    .count();

            return new SourceMetadata(
                    rawSignals,
                    directLinks,
                    rawLinks,
                    metricMetadata,
                    domains.stream().filter(value -> value != null && !value.isBlank()).distinct().sorted(String::compareToIgnoreCase).toList(),
                    unmappedSignals
            );
        }

        private static BigDecimal confidenceOrDefault(BigDecimal value) {
            return value == null ? DEFAULT_LINK_CONFIDENCE : value;
        }

        int metricCount() {
            return metrics.size();
        }

        List<String> metricCodes() {
            return metrics.stream()
                    .map(metadata -> metadata.metric().getCode())
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }

        List<String> groupCodes() {
            return metrics.stream()
                    .map(MetricMetadata::group)
                    .filter(Objects::nonNull)
                    .sorted(Comparator.comparingInt(AgentOpsMetricGroup::getSortOrder))
                    .map(AgentOpsMetricGroup::getCode)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();
        }
    }

    private record MetricMetadata(
            AgentOpsMetricDefinition metric,
            AgentOpsMetricGroup group,
            BigDecimal linkConfidence,
            List<String> domains
    ) {
    }

    private record MetricThreatAccumulator(
            MetricMetadata metric,
            List<SourceHealthResponse.NegativeSourceImpactDto> sources
    ) {
    }

    private record SourceProblemStats(
            int openEvents,
            int staleSignals,
            int unmappedSignals,
            int brokenPipelines,
            int schemaIssues,
            List<String> problemTypes
    ) {

        int total() {
            return openEvents + staleSignals + unmappedSignals + brokenPipelines + schemaIssues;
        }
    }

    private record RowWithStats(
            SourceHealthResponse.SourceHealthRowDto row,
            SourceProblemStats stats
    ) {
    }
}
