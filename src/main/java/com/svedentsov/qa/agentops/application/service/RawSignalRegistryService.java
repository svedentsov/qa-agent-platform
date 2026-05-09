package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.request.SignalMetricLinksUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalStatusUpdateRequest;
import com.svedentsov.qa.agentops.api.dto.request.SignalUpsertRequest;
import com.svedentsov.qa.agentops.api.dto.response.AgentOpsAuditEventResponse;
import com.svedentsov.qa.agentops.api.dto.response.RawSignalRegistryResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricGroup;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricGroupRepository;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignalMetricLink;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalMetricLinkRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalQualityEventRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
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

@Service
@RequiredArgsConstructor
public class RawSignalRegistryService {

    private static final int MAX_PAGE_SIZE = 10_000;
    private static final int DEFAULT_RUN_LIMIT = 50;
    private static final int DEFAULT_HISTORY_LIMIT = 50;
    private static final int RELATED_RUN_LOOKBACK_DAYS = 30;
    private static final BigDecimal DEFAULT_MISSING_RATE_ATTENTION_THRESHOLD = new BigDecimal("0.0002");
    private static final BigDecimal DEFAULT_MISSING_RATE_CRITICAL_THRESHOLD = new BigDecimal("0.0050");
    private static final long DEFAULT_FRESHNESS_ATTENTION_SECONDS = 300L;
    private static final long DEFAULT_FRESHNESS_CRITICAL_SECONDS = 900L;
    private static final BigDecimal DEFAULT_VOLUME_DELTA_ATTENTION_PERCENT = new BigDecimal("20");
    private static final Set<String> ALLOWED_SIGNAL_TYPES = Set.of("raw", "derived");
    private static final Set<String> ALLOWED_SIGNAL_STATUSES = Set.of("draft", "active", "archived");
    private static final TypeReference<Map<String, Object>> RUN_PAYLOAD_TYPE = new TypeReference<>() {
    };

    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsRawSignalMetricLinkRepository rawSignalMetricLinkRepository;
    private final AgentOpsSignalSourceRepository sourceRepository;
    private final AgentOpsSignalQualityEventRepository qualityEventRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsMetricGroupRepository metricGroupRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsAuditService auditService;
    private final AgentOpsActorResolver actorResolver;
    private final AgentOpsJsonService jsonService;

    public Mono<RawSignalRegistryResponse> searchSignals(
            String query,
            UUID sourceId,
            String category,
            String domain,
            String qualityStatus,
            Boolean required,
            Boolean usedInMetrics,
            int offset,
            int limit,
            String sort
    ) {
        return searchSignals(query, null, sourceId, category, domain, qualityStatus, null, required, usedInMetrics, null, offset, limit, sort);
    }

    public Mono<RawSignalRegistryResponse> searchSignals(
            String query,
            String signalType,
            UUID sourceId,
            String category,
            String domain,
            String qualityStatus,
            String status,
            Boolean required,
            Boolean usedInMetrics,
            Boolean hasWarnings,
            int offset,
            int limit,
            String sort
    ) {
        int safeOffset = Math.max(offset, 0);
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        Mono<List<AgentOpsRawSignal>> signalsMono = rawSignalRepository.findAllByOrderByCodeAsc().collectList();
        Mono<List<AgentOpsSignalSource>> sourcesMono = sourceRepository.findByActiveTrueOrderByCodeAsc().collectList();

        return signalsMono.zipWith(sourcesMono)
                .flatMap(tuple -> loadRegistryMetadata(tuple.getT1())
                        .map(metadata -> {
                            List<AgentOpsRawSignal> signals = tuple.getT1();
                            Map<UUID, AgentOpsSignalSource> sourceMap = tuple.getT2().stream()
                                    .collect(Collectors.toMap(AgentOpsSignalSource::getId, Function.identity(), (left, right) -> left, LinkedHashMap::new));
                            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal = metadata.linksBySignal();

                            List<AgentOpsRawSignal> filtered = signals.stream()
                                    .filter(signal -> matchesQuery(signal, sourceMap.get(signal.getSourceId()), query))
                                    .filter(signal -> matchesSignalType(signal, signalType))
                                    .filter(signal -> sourceId == null || Objects.equals(signal.getSourceId(), sourceId))
                                    .filter(signal -> matchesValue(signal.getCategory(), category))
                                    .filter(signal -> contains(jsonService.toStringList(signal.getDomains()), domain))
                                    .filter(signal -> matchesQualityStatus(signal, qualityStatus, metadata.eventsForSignal(signal)))
                                    .filter(signal -> matchesValue(statusOfSignal(signal), status))
                                    .filter(signal -> required == null || signal.isRequired() == required)
                                    .filter(signal -> matchesUsedInMetrics(signal, usedInMetrics, linksBySignal))
                                    .filter(signal -> hasWarnings == null || hasSignalWarnings(signal, linksBySignal, metadata) == hasWarnings)
                                    .sorted(signalComparator(sort, sourceMap, linksBySignal, metadata))
                                    .toList();

                            List<RawSignalRegistryResponse.RawSignalSummaryDto> page = filtered.stream()
                                    .skip(safeOffset)
                                    .limit(safeLimit)
                                    .map(signal -> mapSummary(signal, sourceMap.get(signal.getSourceId()), linksBySignal.getOrDefault(signal.getId(), List.of()), metadata.eventsForSignal(signal)))
                                    .toList();

                            return RawSignalRegistryResponse.builder()
                                    .items(page)
                                    .sources(buildSourceFacets(tuple.getT2(), signals))
                                    .counts(buildCounts(signals, metadata))
                                    .facets(buildFacets(signals, linksBySignal, metadata))
                                    .pageMeta(RawSignalRegistryResponse.PageMetaDto.builder()
                                            .offset(safeOffset)
                                            .limit(safeLimit)
                                            .returned(page.size())
                                            .total(filtered.size())
                                            .hasMore(safeOffset + page.size() < filtered.size())
                                            .build())
                                    .build();
                        }));
    }

    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> getSignalDetail(UUID signalId) {
        return rawSignalRepository.findById(signalId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal not found: " + signalId)))
                .flatMap(signal -> Mono.zip(
                                sourceRepository.findById(signal.getSourceId())
                                        .map(Optional::of)
                                        .defaultIfEmpty(Optional.empty()),
                                rawSignalMetricLinkRepository.findBySignalId(signal.getId()).collectList(),
                                qualityEventRepository.findEvents(signal.getSourceId(), false, 100).collectList(),
                                metricGroupRepository.findAllByOrderBySortOrderAsc().collectMap(AgentOpsMetricGroup::getId),
                                getRelatedRunsForSignal(signal, DEFAULT_RUN_LIMIT).collectList(),
                                auditService.getAuditEvents("raw_signal", signal.getId(), DEFAULT_HISTORY_LIMIT).collectList()
                        )
                        .flatMap(tuple -> {
                            AgentOpsSignalSource source = tuple.getT1().orElse(null);
                            List<AgentOpsRawSignalMetricLink> links = tuple.getT2();
                            List<AgentOpsSignalQualityEvent> events = tuple.getT3().stream()
                                    .filter(event -> signal.getCode().equalsIgnoreCase(signalCodeFromEvent(event)))
                                    .toList();
                            Map<UUID, AgentOpsMetricGroup> groups = tuple.getT4();
                            List<UUID> metricIds = links.stream()
                                    .map(AgentOpsRawSignalMetricLink::getMetricId)
                                    .filter(Objects::nonNull)
                                    .distinct()
                                    .toList();
                            Mono<Map<UUID, AgentOpsMetricDefinition>> metricsMono = metricIds.isEmpty()
                                    ? Mono.just(Map.of())
                                    : metricDefinitionRepository.findAllById(metricIds).collectMap(AgentOpsMetricDefinition::getId);
                            return metricsMono.map(metrics -> {
                                List<RawSignalRegistryResponse.RelatedRunDto> relatedRuns = tuple.getT5();
                                List<RawSignalRegistryResponse.MetricUsageDto> metricUsages = links.stream()
                                        .map(link -> mapMetricUsage(link, metrics.get(link.getMetricId()), groups))
                                        .filter(Objects::nonNull)
                                        .toList();
                                return RawSignalRegistryResponse.RawSignalDetailResponse.builder()
                                        .signal(mapSummary(signal, source, links, events))
                                        .source(mapSource(source))
                                        .metrics(metricUsages)
                                        .sampleValues(sampleValuesFromRuns(relatedRuns))
                                        .quality(mapQuality(signal, metricUsages.size(), events))
                                        .warnings(buildWarnings(signal, metricUsages.size(), events))
                                        .events(events.stream().map(this::mapEvent).toList())
                                        .derivedSignals(jsonService.toStringList(signal.getDerivedSignalCodes()))
                                        .sourceSignals(jsonService.toStringList(signal.getSourceSignalCodes()))
                                        .relatedRuns(relatedRuns)
                                        .history(tuple.getT6().stream().map(this::mapHistoryEvent).toList())
                                        .build();
                            });
                        }));
    }

    public Mono<RawSignalRegistryResponse.RawSignalFiltersResponse> getFilters() {
        return getFilters(null);
    }

    public Mono<RawSignalRegistryResponse.RawSignalFiltersResponse> getFilters(String signalType) {
        Mono<List<AgentOpsRawSignal>> signalsMono = rawSignalRepository.findAllByOrderByCodeAsc().collectList();
        Mono<List<AgentOpsSignalSource>> sourcesMono = sourceRepository.findByActiveTrueOrderByCodeAsc().collectList();
        return signalsMono.zipWith(sourcesMono)
                .flatMap(tuple -> loadRegistryMetadata(tuple.getT1())
                        .map(metadata -> {
                            List<AgentOpsRawSignal> scopedSignals = tuple.getT1().stream()
                                    .filter(signal -> matchesSignalType(signal, signalType))
                                    .toList();
                            return RawSignalRegistryResponse.RawSignalFiltersResponse.builder()
                                    .sources(buildSourceFacets(tuple.getT2(), scopedSignals))
                                    .facets(buildFacets(scopedSignals, metadata.linksBySignal(), metadata))
                                    .build();
                        }));
    }

    public Flux<RawSignalRegistryResponse.RelatedRunDto> getRelatedRuns(UUID signalId, int limit) {
        return rawSignalRepository.findById(signalId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal not found: " + signalId)))
                .flatMapMany(signal -> getRelatedRunsForSignal(signal, limit));
    }

    public Flux<RawSignalRegistryResponse.SignalHistoryEventDto> getSignalHistory(UUID signalId, int limit) {
        return rawSignalRepository.findById(signalId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal not found: " + signalId)))
                .flatMapMany(signal -> auditService.getAuditEvents("raw_signal", signal.getId(), Math.max(limit, 1))
                        .map(this::mapHistoryEvent));
    }

    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> createSignal(SignalUpsertRequest request) {
        validateSignalRequest(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ensureSignalCodeAvailable(code, null)
                        .then(sourceRepository.findById(request.sourceId()))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal source not found: " + request.sourceId())))
                        .flatMap(source -> {
                            AgentOpsRawSignal signal = applySignalRequest(
                                    AgentOpsRawSignal.builder()
                                            .id(UUID.randomUUID())
                                            .code(code)
                                            .createdAt(now())
                                            .updatedAt(now())
                                            .build(),
                                    request,
                                    code,
                                    actor
                            );
                            return rawSignalRepository.save(signal);
                        })
                        .flatMap(saved -> auditService.record(
                                        null,
                                        "raw_signal",
                                        saved.getId(),
                                        "create",
                                        actor,
                                        Map.of("code", saved.getCode(), "signalType", signalTypeOf(saved))
                                )
                                .then(getSignalDetail(saved.getId()))));
    }

    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> updateSignal(UUID signalId, SignalUpsertRequest request) {
        validateSignalRequest(request);
        String code = normalizeCode(request.code());
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> ensureSignalCodeAvailable(code, signalId)
                        .then(sourceRepository.findById(request.sourceId()))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal source not found: " + request.sourceId())))
                        .then(rawSignalRepository.findById(signalId))
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal not found: " + signalId)))
                        .flatMap(signal -> {
                            AgentOpsRawSignal updated = applySignalRequest(signal, request, code, actor);
                            updated.setUpdatedAt(now());
                            return rawSignalRepository.save(updated);
                        })
                        .flatMap(saved -> auditService.record(
                                        null,
                                        "raw_signal",
                                        saved.getId(),
                                        "update",
                                        actor,
                                        Map.of("code", saved.getCode(), "signalType", signalTypeOf(saved))
                                )
                                .then(getSignalDetail(saved.getId()))));
    }

    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> updateSignalStatus(UUID signalId, SignalStatusUpdateRequest request) {
        if (request == null || request.status() == null || request.status().isBlank()) {
            return Mono.error(new IllegalArgumentException("status is required"));
        }
        String status = request.status().trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_SIGNAL_STATUSES.contains(status)) {
            return Mono.error(new IllegalArgumentException("Unsupported signal status: " + request.status()));
        }
        return actorResolver.resolve(request.changedBy())
                .flatMap(actor -> rawSignalRepository.findById(signalId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal not found: " + signalId)))
                        .flatMap(signal -> {
                            signal.setStatus(status);
                            signal.setChangedBy(actor);
                            signal.setUpdatedAt(now());
                            return rawSignalRepository.save(signal);
                        })
                        .flatMap(saved -> auditService.record(
                                        null,
                                        "raw_signal",
                                        saved.getId(),
                                        "status_update",
                                        actor,
                                        Map.of("status", status)
                                )
                                .then(getSignalDetail(saved.getId()))));
    }

    public Mono<RawSignalRegistryResponse.RawSignalDetailResponse> updateSignalMetricLinks(UUID signalId, SignalMetricLinksUpdateRequest request) {
        List<SignalMetricLinksUpdateRequest.SignalMetricLinkRequest> requestedLinks = request == null || request.links() == null
                ? List.of()
                : request.links();
        String requestedActor = request == null ? null : request.changedBy();
        return actorResolver.resolve(requestedActor)
                .flatMap(actor -> rawSignalRepository.findById(signalId)
                        .switchIfEmpty(Mono.error(new IllegalArgumentException("Signal not found: " + signalId)))
                        .flatMap(signal -> resolveMetricLinks(signal.getId(), requestedLinks)
                                .flatMap(links -> rawSignalMetricLinkRepository.deleteBySignalId(signal.getId())
                                        .thenMany(Flux.fromIterable(links).flatMap(rawSignalMetricLinkRepository::save))
                                        .then(auditService.record(
                                                null,
                                                "raw_signal",
                                                signal.getId(),
                                                "metric_links_update",
                                                actor,
                                                Map.of("linkCount", links.size())
                                        ))
                                        .then(getSignalDetail(signal.getId())))));
    }

    private Mono<List<AgentOpsRawSignalMetricLink>> resolveMetricLinks(
            UUID signalId,
            List<SignalMetricLinksUpdateRequest.SignalMetricLinkRequest> requestedLinks
    ) {
        return Flux.fromIterable(requestedLinks)
                .concatMap(link -> resolveMetricId(link)
                        .map(metricId -> AgentOpsRawSignalMetricLink.builder()
                                .id(UUID.randomUUID())
                                .signalId(signalId)
                                .metricId(metricId)
                                .role(defaultString(link.role(), "primary").toLowerCase(Locale.ROOT))
                                .confidence(link.confidence())
                                .createdAt(now())
                                .build()))
                .collectList();
    }

    private Mono<UUID> resolveMetricId(SignalMetricLinksUpdateRequest.SignalMetricLinkRequest link) {
        if (link.metricId() != null) {
            return metricDefinitionRepository.findById(link.metricId())
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + link.metricId())))
                    .map(AgentOpsMetricDefinition::getId);
        }
        if (link.metricCode() != null && !link.metricCode().isBlank()) {
            String code = normalizeCode(link.metricCode());
            return metricDefinitionRepository.findByCode(code)
                    .switchIfEmpty(Mono.error(new IllegalArgumentException("Metric definition not found: " + code)))
                    .map(AgentOpsMetricDefinition::getId);
        }
        return Mono.error(new IllegalArgumentException("metricId or metricCode is required for signal metric link"));
    }

    private Mono<RegistryMetadata> loadRegistryMetadata(List<AgentOpsRawSignal> signals) {
        List<UUID> signalIds = signals.stream()
                .map(AgentOpsRawSignal::getId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Mono<List<AgentOpsRawSignalMetricLink>> linksMono = signalIds.isEmpty()
                ? Mono.just(List.of())
                : rawSignalMetricLinkRepository.findBySignalIds(signalIds.toArray(UUID[]::new)).collectList();
        Mono<List<AgentOpsSignalQualityEvent>> eventsMono = qualityEventRepository.findEvents(null, true, MAX_PAGE_SIZE)
                .collectList();
        return linksMono.zipWith(eventsMono)
                .map(tuple -> new RegistryMetadata(
                        tuple.getT1().stream()
                                .filter(link -> link.getSignalId() != null)
                                .collect(Collectors.groupingBy(AgentOpsRawSignalMetricLink::getSignalId, LinkedHashMap::new, Collectors.toList())),
                        tuple.getT2().stream()
                                .filter(event -> !signalCodeFromEvent(event).isBlank())
                                .collect(Collectors.groupingBy(event -> signalCodeFromEvent(event).toLowerCase(Locale.ROOT), LinkedHashMap::new, Collectors.toList()))
                ));
    }

    private RawSignalRegistryResponse.RawSignalSummaryDto mapSummary(
            AgentOpsRawSignal signal,
            AgentOpsSignalSource source,
            List<AgentOpsRawSignalMetricLink> metricLinks,
            List<AgentOpsSignalQualityEvent> events
    ) {
        List<String> derivedSignals = jsonService.toStringList(signal.getDerivedSignalCodes());
        List<String> sourceSignals = jsonService.toStringList(signal.getSourceSignalCodes());
        int usedInMetricsCount = metricLinks == null ? 0 : metricLinks.size();
        return RawSignalRegistryResponse.RawSignalSummaryDto.builder()
                .id(signal.getId())
                .code(signal.getCode())
                .displayName(signal.getDisplayName())
                .category(signal.getCategory())
                .signalType(signalTypeOf(signal))
                .status(statusOfSignal(signal))
                .source(mapSource(source))
                .dataType(signal.getDataType())
                .unit(signal.getUnit())
                .frequency(signal.getFrequency())
                .required(signal.isRequired())
                .derivedSignalCount(derivedSignals.size())
                .sourceSignalCount(sourceSignals.size())
                .usedInMetricsCount(usedInMetricsCount)
                .domains(jsonService.toStringList(signal.getDomains()))
                .quality(mapQuality(signal, usedInMetricsCount, events))
                .formula(signal.getFormula())
                .formulaConfig(toMap(signal.getFormulaConfig()))
                .owner(signal.getOwner())
                .description(signal.getDescription())
                .changedBy(signal.getChangedBy())
                .lastSeenAt(signal.getLastSeenAt())
                .build();
    }

    private RawSignalRegistryResponse.SourceDto mapSource(AgentOpsSignalSource source) {
        if (source == null) {
            return null;
        }
        return RawSignalRegistryResponse.SourceDto.builder()
                .id(source.getId())
                .code(source.getCode())
                .name(source.getName())
                .sourceType(source.getSourceType())
                .owner(source.getOwner())
                .schemaVersion(source.getSchemaVersion())
                .build();
    }

    private RawSignalRegistryResponse.MetricUsageDto mapMetricUsage(
            AgentOpsRawSignalMetricLink link,
            AgentOpsMetricDefinition metric,
            Map<UUID, AgentOpsMetricGroup> groups
    ) {
        if (metric == null) {
            return null;
        }
        AgentOpsMetricGroup group = groups.get(metric.getGroupId());
        return RawSignalRegistryResponse.MetricUsageDto.builder()
                .metricId(metric.getId())
                .code(metric.getCode())
                .name(metric.getName())
                .groupCode(group == null ? null : group.getCode())
                .groupName(group == null ? null : displayGroupName(group))
                .role(defaultString(link.getRole(), "primary"))
                .confidence(link.getConfidence())
                .direction(metric.getDirection())
                .unit(metric.getUnit())
                .status(statusOf(metric))
                .domains(jsonService.toStringList(metric.getDomains()))
                .build();
    }

    private RawSignalRegistryResponse.QualitySummaryDto mapQuality(
            AgentOpsRawSignal signal,
            int usedInMetricsCount,
            List<AgentOpsSignalQualityEvent> events
    ) {
        List<RawSignalRegistryResponse.QualityWarningDto> warnings = buildWarnings(signal, usedInMetricsCount, events);
        String status = effectiveQualityStatus(signal, warnings);
        return RawSignalRegistryResponse.QualitySummaryDto.builder()
                .status(status)
                .label(qualityLabel(status))
                .hasWarnings(!warnings.isEmpty())
                .missingRate(defaultBigDecimal(signal.getMissingRate()))
                .freshnessSeconds(signal.getFreshnessSeconds())
                .volume7d(signal.getVolume7d())
                .volume24h(signal.getVolume24h())
                .volume7dAvg(signal.getVolume7dAvg())
                .volumeDeltaPercent(signal.getVolumeDeltaPercent())
                .duplicateRate(defaultBigDecimal(signal.getDuplicateRate()))
                .lastSeenAt(signal.getLastSeenAt())
                .build();
    }

    private RawSignalRegistryResponse.SignalQualityEventDto mapEvent(AgentOpsSignalQualityEvent event) {
        return RawSignalRegistryResponse.SignalQualityEventDto.builder()
                .id(event.getId())
                .sourceId(event.getSourceId())
                .eventType(event.getEventType())
                .severity(normalizeSeverity(event.getSeverity()))
                .title(event.getTitle())
                .description(event.getDescription())
                .payload(eventPayload(event))
                .detectedAt(event.getDetectedAt())
                .resolvedAt(event.getResolvedAt())
                .build();
    }

    private RawSignalRegistryResponse.SignalHistoryEventDto mapHistoryEvent(AgentOpsAuditEventResponse event) {
        return RawSignalRegistryResponse.SignalHistoryEventDto.builder()
                .id(event.id())
                .action(event.action())
                .actor(event.actor())
                .details(event.details())
                .createdAt(event.createdAt())
                .build();
    }

    private List<RawSignalRegistryResponse.QualityWarningDto> buildWarnings(
            AgentOpsRawSignal signal,
            int usedInMetricsCount,
            List<AgentOpsSignalQualityEvent> events
    ) {
        List<RawSignalRegistryResponse.QualityWarningDto> eventWarnings = events.stream()
                .map(event -> RawSignalRegistryResponse.QualityWarningDto.builder()
                        .severity(normalizeSeverity(event.getSeverity()))
                        .title(event.getTitle())
                        .description(event.getDescription())
                        .metricImpact(metricImpactText(usedInMetricsCount))
                        .detectedAt(event.getDetectedAt())
                        .build())
                .toList();
        List<RawSignalRegistryResponse.QualityWarningDto> metricWarnings = buildMetricWarnings(signal, usedInMetricsCount);
        return java.util.stream.Stream.concat(eventWarnings.stream(), metricWarnings.stream()).toList();
    }

    private List<RawSignalRegistryResponse.QualityWarningDto> buildMetricWarnings(AgentOpsRawSignal signal, int usedInMetricsCount) {
        List<RawSignalRegistryResponse.QualityWarningDto> warnings = new ArrayList<>();
        BigDecimal missingRate = defaultBigDecimal(signal.getMissingRate());
        BigDecimal missingWarn = threshold(signal, "missingRateWarning", DEFAULT_MISSING_RATE_ATTENTION_THRESHOLD);
        BigDecimal missingCritical = threshold(signal, "missingRateCritical", DEFAULT_MISSING_RATE_CRITICAL_THRESHOLD);
        if (missingRate.compareTo(missingWarn) >= 0) {
            warnings.add(RawSignalRegistryResponse.QualityWarningDto.builder()
                    .severity(missingRate.compareTo(missingCritical) >= 0 ? "critical" : "medium")
                    .title("Повышенная доля пропусков")
                    .description("Доля пропусков сигнала выше контрольного порога.")
                    .metricImpact(metricImpactText(usedInMetricsCount))
                    .detectedAt(signal.getLastSeenAt())
                    .build());
        }
        Long freshnessSeconds = signal.getFreshnessSeconds();
        long freshnessWarn = thresholdLong(signal, "freshnessWarningSeconds", DEFAULT_FRESHNESS_ATTENTION_SECONDS);
        long freshnessCritical = thresholdLong(signal, "freshnessCriticalSeconds", DEFAULT_FRESHNESS_CRITICAL_SECONDS);
        if (freshnessSeconds != null && freshnessSeconds >= freshnessWarn) {
            warnings.add(RawSignalRegistryResponse.QualityWarningDto.builder()
                    .severity(freshnessSeconds >= freshnessCritical ? "critical" : "medium")
                    .title("Сигнал давно не обновлялся")
                    .description("Свежесть сигнала ниже ожидаемой для оперативных метрик.")
                    .metricImpact(metricImpactText(usedInMetricsCount))
                    .detectedAt(signal.getLastSeenAt())
                    .build());
        }
        BigDecimal volumeDelta = signal.getVolumeDeltaPercent();
        BigDecimal volumeWarn = threshold(signal, "volumeDeltaWarningPercent", DEFAULT_VOLUME_DELTA_ATTENTION_PERCENT);
        if (volumeDelta != null && volumeDelta.abs().compareTo(volumeWarn) >= 0) {
            warnings.add(RawSignalRegistryResponse.QualityWarningDto.builder()
                    .severity("medium")
                    .title("Колебания объема данных")
                    .description("Объем сигнала заметно отличается от среднего за 7 дней.")
                    .metricImpact(metricImpactText(usedInMetricsCount))
                    .detectedAt(signal.getLastSeenAt())
                    .build());
        }
        String status = defaultString(signal.getQualityStatus(), "good");
        if (warnings.isEmpty() && ("attention".equalsIgnoreCase(status) || "critical".equalsIgnoreCase(status))) {
            warnings.add(RawSignalRegistryResponse.QualityWarningDto.builder()
                    .severity("critical".equalsIgnoreCase(status) ? "critical" : "medium")
                    .title("Требуется проверка качества")
                    .description("Статус качества сигнала указывает на риск искажения расчетов.")
                    .metricImpact(metricImpactText(usedInMetricsCount))
                    .detectedAt(signal.getLastSeenAt())
                    .build());
        }
        return warnings;
    }

    private List<RawSignalRegistryResponse.SourceFacetDto> buildSourceFacets(
            List<AgentOpsSignalSource> sources,
            List<AgentOpsRawSignal> signals
    ) {
        Map<UUID, Long> signalCounts = signals.stream()
                .filter(signal -> signal.getSourceId() != null)
                .collect(Collectors.groupingBy(AgentOpsRawSignal::getSourceId, Collectors.counting()));
        return sources.stream()
                .map(source -> RawSignalRegistryResponse.SourceFacetDto.builder()
                        .id(source.getId())
                        .code(source.getCode())
                        .name(source.getName())
                        .sourceType(source.getSourceType())
                        .signalsCount(signalCounts.getOrDefault(source.getId(), 0L))
                        .build())
                .toList();
    }

    private RawSignalRegistryResponse.CountsDto buildCounts(List<AgentOpsRawSignal> signals, RegistryMetadata metadata) {
        long raw = signals.stream().filter(signal -> "raw".equals(signalTypeOf(signal))).count();
        long derived = signals.stream().filter(signal -> "derived".equals(signalTypeOf(signal))).count();
        long critical = signals.stream().filter(signal -> "critical".equals(effectiveQualityStatus(signal, signalWarnings(signal, metadata)))).count();
        long warning = signals.stream()
                .filter(signal -> {
                    String status = effectiveQualityStatus(signal, signalWarnings(signal, metadata));
                    return "attention".equals(status) || "good_with_warnings".equals(status);
                })
                .count();
        return RawSignalRegistryResponse.CountsDto.builder()
                .all(signals.size())
                .raw(raw)
                .derived(derived)
                .warning(warning)
                .critical(critical)
                .build();
    }

    private RawSignalRegistryResponse.FacetsDto buildFacets(
            List<AgentOpsRawSignal> signals,
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal,
            RegistryMetadata metadata
    ) {
        return RawSignalRegistryResponse.FacetsDto.builder()
                .categories(counts(signals.stream().map(AgentOpsRawSignal::getCategory).toList()))
                .domains(counts(signals.stream().flatMap(signal -> jsonService.toStringList(signal.getDomains()).stream()).toList()))
                .qualityStatuses(counts(signals.stream().map(signal -> effectiveQualityStatus(signal, signalWarnings(signal, metadata))).toList()))
                .signalTypes(counts(signals.stream().map(this::signalTypeOf).toList()))
                .statuses(counts(signals.stream().map(this::statusOfSignal).toList()))
                .owners(counts(signals.stream().map(AgentOpsRawSignal::getOwner).toList()))
                .required(counts(signals.stream().map(signal -> Boolean.toString(signal.isRequired())).toList()))
                .usedInMetrics(counts(signals.stream()
                        .map(signal -> Boolean.toString(!linksBySignal.getOrDefault(signal.getId(), List.of()).isEmpty()))
                        .toList()))
                .hasWarnings(counts(signals.stream()
                        .map(signal -> Boolean.toString(!signalWarnings(signal, metadata).isEmpty()))
                        .toList()))
                .build();
    }

    private List<RawSignalRegistryResponse.FacetCountDto> counts(List<String> values) {
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .collect(Collectors.groupingBy(Function.identity(), LinkedHashMap::new, Collectors.counting()))
                .entrySet()
                .stream()
                .map(entry -> RawSignalRegistryResponse.FacetCountDto.builder()
                        .value(entry.getKey())
                        .count(entry.getValue())
                        .build())
                .toList();
    }

    private Comparator<AgentOpsRawSignal> signalComparator(
            String sort,
            Map<UUID, AgentOpsSignalSource> sources,
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal,
            RegistryMetadata metadata
    ) {
        String normalized = sort == null ? "code" : sort.trim().toLowerCase(Locale.ROOT);
        Comparator<AgentOpsRawSignal> comparator = switch (normalized) {
            case "category" -> Comparator.comparing(AgentOpsRawSignal::getCategory, Comparator.nullsLast(String::compareToIgnoreCase));
            case "source" -> Comparator.comparing((AgentOpsRawSignal signal) -> sourceCode(signal, sources), Comparator.nullsLast(String::compareToIgnoreCase));
            case "quality" -> Comparator.comparingInt(signal -> qualityRank(signal, metadata));
            case "missingrate" -> Comparator.comparing(AgentOpsRawSignal::getMissingRate, Comparator.nullsLast(Comparator.reverseOrder()));
            case "freshness", "lastseen" -> Comparator.comparing(AgentOpsRawSignal::getLastSeenAt, Comparator.nullsLast(Comparator.reverseOrder()));
            case "usedinmetrics" -> Comparator.comparingInt((AgentOpsRawSignal signal) -> linksBySignal.getOrDefault(signal.getId(), List.of()).size()).reversed();
            case "type", "signaltype" -> Comparator.comparing(this::signalTypeOf, Comparator.nullsLast(String::compareToIgnoreCase));
            case "status" -> Comparator.comparing(this::statusOfSignal, Comparator.nullsLast(String::compareToIgnoreCase));
            default -> Comparator.comparing(AgentOpsRawSignal::getCode, Comparator.nullsLast(String::compareToIgnoreCase));
        };
        return comparator.thenComparing(AgentOpsRawSignal::getCode, Comparator.nullsLast(String::compareToIgnoreCase));
    }

    private Flux<RawSignalRegistryResponse.RelatedRunDto> getRelatedRunsForSignal(AgentOpsRawSignal signal, int limit) {
        int safeLimit = Math.min(Math.max(limit, 1), MAX_PAGE_SIZE);
        Instant end = Instant.now();
        Instant start = end.minusSeconds(RELATED_RUN_LOOKBACK_DAYS * 24L * 60L * 60L);
        return runReadModelRepository
                .findRuns(start, end, null, Math.max(safeLimit * 4, safeLimit))
                .flatMap(run -> Mono.justOrEmpty(mapRelatedRun(signal, run)))
                .take(safeLimit);
    }

    private RawSignalRegistryResponse.RelatedRunDto mapRelatedRun(AgentOpsRawSignal signal, AgentRunReadModel run) {
        BigDecimal value = runValue(signal, run);
        if (value == null) {
            return null;
        }
        return RawSignalRegistryResponse.RelatedRunDto.builder()
                .runId(run.id())
                .runKey(run.id() == null ? null : run.id().toString())
                .agentName(run.agentName())
                .status(normalizeRunStatus(run.status()))
                .verdict(run.verdict())
                .value(value)
                .startedAt(run.startedAt())
                .build();
    }

    private List<Map<String, Object>> sampleValuesFromRuns(List<RawSignalRegistryResponse.RelatedRunDto> runs) {
        if (runs == null || runs.isEmpty()) {
            return List.of();
        }
        return runs.stream()
                .map(run -> {
                    Map<String, Object> value = new LinkedHashMap<>();
                    value.put("runId", run.runId());
                    value.put("runKey", run.runKey());
                    value.put("agentName", run.agentName());
                    value.put("status", run.status());
                    value.put("verdict", run.verdict());
                    value.put("value", run.value());
                    value.put("timestamp", run.startedAt());
                    return value;
                })
                .toList();
    }

    private BigDecimal runValue(AgentOpsRawSignal signal, AgentRunReadModel run) {
        if (signal == null || run == null) {
            return null;
        }
        BigDecimal directValue = rawRunValue(signal.getCode(), run);
        if (directValue != null) {
            return directValue;
        }
        return formulaRunValue(signal, run);
    }

    private BigDecimal rawRunValue(String signalCode, AgentRunReadModel run) {
        if (signalCode == null || run == null) {
            return null;
        }
        BigDecimal typedValue = switch (signalCode.toLowerCase(Locale.ROOT)) {
            case "prompt_tokens" -> bigDecimalValue(run.inputTokens());
            case "completion_tokens" -> bigDecimalValue(run.outputTokens());
            case "total_tokens" -> bigDecimalValue(run.totalTokens());
            case "total_cost_usd" -> bigDecimalValue(run.costUsd());
            case "cost_per_1k_tokens" -> costPerThousandTokens(run);
            case "latency_ms" -> bigDecimalValue(run.durationMs());
            case "latency_sec" -> run.durationMs() == null
                    ? null
                    : BigDecimal.valueOf(run.durationMs()).divide(BigDecimal.valueOf(1000), 4, RoundingMode.HALF_UP);
            case "retry_count" -> bigDecimalValue(run.retryCount());
            case "retry_rate" -> run.retryCount() == null ? null : BigDecimal.valueOf(run.retryCount() > 0 ? 1 : 0);
            default -> null;
        };
        if (typedValue != null) {
            return typedValue;
        }
        BigDecimal outputValue = payloadSignalValue(run.outputResult(), signalCode);
        return outputValue != null ? outputValue : payloadSignalValue(run.inputPayload(), signalCode);
    }

    private BigDecimal formulaRunValue(AgentOpsRawSignal signal, AgentRunReadModel run) {
        Map<String, Object> config = toMap(signal.getFormulaConfig());
        String operator = defaultString(stringValue(config.get("operator")), "").toLowerCase(Locale.ROOT);
        return switch (operator) {
            case "sum" -> sumInputs(config, run);
            case "divide" -> divideInput(config, run);
            case "ratio_per_1000" -> ratioPerThousand(config, run);
            case "rate" -> rateInput(config, run);
            case "average" -> rawRunValue(stringValue(config.get("input")), run);
            default -> null;
        };
    }

    private BigDecimal sumInputs(Map<String, Object> config, AgentRunReadModel run) {
        List<String> inputs = stringList(config.get("inputs"));
        if (inputs.isEmpty()) {
            return null;
        }
        BigDecimal total = BigDecimal.ZERO;
        boolean hasValue = false;
        for (String input : inputs) {
            BigDecimal value = rawRunValue(input, run);
            if (value != null) {
                total = total.add(value);
                hasValue = true;
            }
        }
        return hasValue ? total : null;
    }

    private BigDecimal divideInput(Map<String, Object> config, AgentRunReadModel run) {
        BigDecimal input = rawRunValue(stringValue(config.get("input")), run);
        BigDecimal by = bigDecimalValue(config.get("by"));
        if (input == null || by == null || BigDecimal.ZERO.compareTo(by) == 0) {
            return null;
        }
        return input.divide(by, 6, RoundingMode.HALF_UP);
    }

    private BigDecimal ratioPerThousand(Map<String, Object> config, AgentRunReadModel run) {
        BigDecimal numerator = rawRunValue(stringValue(config.get("numerator")), run);
        BigDecimal denominator = rawRunValue(stringValue(config.get("denominator")), run);
        if (numerator == null || denominator == null || BigDecimal.ZERO.compareTo(denominator) == 0) {
            return null;
        }
        return numerator.multiply(BigDecimal.valueOf(1000)).divide(denominator, 6, RoundingMode.HALF_UP);
    }

    private BigDecimal rateInput(Map<String, Object> config, AgentRunReadModel run) {
        BigDecimal input = rawRunValue(stringValue(config.get("input")), run);
        if (input == null) {
            return null;
        }
        String condition = defaultString(stringValue(config.get("condition")), ">0");
        if (">0".equals(condition)) {
            return input.compareTo(BigDecimal.ZERO) > 0 ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        return input;
    }

    private BigDecimal costPerThousandTokens(AgentRunReadModel run) {
        BigDecimal cost = bigDecimalValue(run.costUsd());
        BigDecimal tokens = bigDecimalValue(run.totalTokens());
        if (tokens == null || BigDecimal.ZERO.compareTo(tokens) == 0) {
            tokens = BigDecimal.valueOf(optionalLongValue(run.inputTokens()) + optionalLongValue(run.outputTokens()));
        }
        if (cost == null || BigDecimal.ZERO.compareTo(tokens) == 0) {
            return null;
        }
        return cost.multiply(BigDecimal.valueOf(1000)).divide(tokens, 6, RoundingMode.HALF_UP);
    }

    private long optionalLongValue(Integer value) {
        return value == null ? 0L : value.longValue();
    }

    private BigDecimal payloadSignalValue(Json payload, String signalCode) {
        if (payload == null || signalCode == null || signalCode.isBlank()) {
            return null;
        }
        Map<String, Object> root = jsonService.read(payload, RUN_PAYLOAD_TYPE, Map.of());
        if (root.isEmpty()) {
            return null;
        }
        List<String> keys = signalKeyVariants(signalCode);
        BigDecimal rootValue = valueByKeys(root, keys);
        if (rootValue != null) {
            return rootValue;
        }
        for (String container : List.of("data", "metrics", "usage", "signals", "result", "scorecard", "quality", "evaluation", "agentops")) {
            Object nested = valueByExactKey(root, container);
            if (nested instanceof Map<?, ?> nestedMap) {
                BigDecimal nestedValue = valueByKeys(nestedMap, keys);
                if (nestedValue != null) {
                    return nestedValue;
                }
            }
        }
        return null;
    }

    private BigDecimal valueByKeys(Map<?, ?> map, List<String> keys) {
        for (String key : keys) {
            Object value = valueByExactKey(map, key);
            BigDecimal parsed = signalValue(value);
            if (parsed != null) {
                return parsed;
            }
        }
        return null;
    }

    private Object valueByExactKey(Map<?, ?> map, String expectedKey) {
        if (map == null || expectedKey == null) {
            return null;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null && expectedKey.equalsIgnoreCase(entry.getKey().toString())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private BigDecimal signalValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool ? BigDecimal.ONE : BigDecimal.ZERO;
        }
        return bigDecimalValue(value);
    }

    private List<String> signalKeyVariants(String signalCode) {
        String normalized = signalCode.trim();
        String camel = snakeToCamel(normalized);
        return List.of(normalized, camel, normalized.replace("_", ""), normalized.replace("-", "_"));
    }

    private String snakeToCamel(String value) {
        String[] parts = value.toLowerCase(Locale.ROOT).split("[_-]+");
        if (parts.length == 0) {
            return value;
        }
        StringBuilder builder = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            if (!parts[i].isBlank()) {
                builder.append(parts[i].substring(0, 1).toUpperCase(Locale.ROOT));
                builder.append(parts[i].substring(1));
            }
        }
        return builder.toString();
    }

    private List<String> stringList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private boolean matchesQuery(AgentOpsRawSignal signal, AgentOpsSignalSource source, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        String normalized = query.trim().toLowerCase(Locale.ROOT);
        return containsText(signal.getCode(), normalized)
                || containsText(signal.getDisplayName(), normalized)
                || containsText(signal.getDescription(), normalized)
                || containsText(signal.getOwner(), normalized)
                || containsText(signal.getFormula(), normalized)
                || containsText(source == null ? null : source.getCode(), normalized)
                || containsText(source == null ? null : source.getName(), normalized)
                || jsonService.toStringList(signal.getSourceSignalCodes()).stream().anyMatch(value -> containsText(value, normalized));
    }

    private boolean matchesSignalType(AgentOpsRawSignal signal, String signalType) {
        if (signalType == null || signalType.isBlank() || "all".equalsIgnoreCase(signalType)) {
            return true;
        }
        return signalType.equalsIgnoreCase(signalTypeOf(signal));
    }

    private boolean matchesQualityStatus(AgentOpsRawSignal signal, String qualityStatus, List<AgentOpsSignalQualityEvent> events) {
        if (qualityStatus == null || qualityStatus.isBlank() || "all".equalsIgnoreCase(qualityStatus)) {
            return true;
        }
        String effective = effectiveQualityStatus(signal, buildWarnings(signal, 0, events));
        if ("warning".equalsIgnoreCase(qualityStatus)) {
            return "attention".equals(effective) || "good_with_warnings".equals(effective);
        }
        return qualityStatus.equalsIgnoreCase(effective) || qualityStatus.equalsIgnoreCase(defaultString(signal.getQualityStatus(), "good"));
    }

    private boolean matchesUsedInMetrics(
            AgentOpsRawSignal signal,
            Boolean usedInMetrics,
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal
    ) {
        boolean signalUsed = !linksBySignal.getOrDefault(signal.getId(), List.of()).isEmpty();
        return usedInMetrics == null || signalUsed == usedInMetrics;
    }

    private boolean hasSignalWarnings(
            AgentOpsRawSignal signal,
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal,
            RegistryMetadata metadata
    ) {
        return !buildWarnings(signal, linksBySignal.getOrDefault(signal.getId(), List.of()).size(), metadata.eventsForSignal(signal)).isEmpty();
    }

    private boolean matchesValue(String currentValue, String expectedValue) {
        if (expectedValue == null || expectedValue.isBlank() || "all".equalsIgnoreCase(expectedValue)) {
            return true;
        }
        return currentValue != null && expectedValue.equalsIgnoreCase(currentValue);
    }

    private boolean contains(List<String> values, String value) {
        if (value == null || value.isBlank() || "all".equalsIgnoreCase(value)) {
            return true;
        }
        return values.stream().anyMatch(item -> value.equalsIgnoreCase(item));
    }

    private boolean containsText(String value, String normalizedQuery) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    private List<RawSignalRegistryResponse.QualityWarningDto> signalWarnings(AgentOpsRawSignal signal, RegistryMetadata metadata) {
        return buildWarnings(signal, metadata.linksBySignal().getOrDefault(signal.getId(), List.of()).size(), metadata.eventsForSignal(signal));
    }

    private String sourceCode(AgentOpsRawSignal signal, Map<UUID, AgentOpsSignalSource> sources) {
        AgentOpsSignalSource source = sources.get(signal.getSourceId());
        return source == null ? null : source.getCode();
    }

    private String signalCodeFromEvent(AgentOpsSignalQualityEvent event) {
        Object signalCode = eventPayload(event).get("signalCode");
        return signalCode == null ? "" : signalCode.toString();
    }

    private Map<String, Object> eventPayload(AgentOpsSignalQualityEvent event) {
        try {
            return jsonService.toMap(event.getPayload());
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private Map<String, Object> toMap(Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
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

    private String statusOf(AgentOpsMetricDefinition metric) {
        if (metric.getStatus() != null && !metric.getStatus().isBlank()) {
            return metric.getStatus().trim().toLowerCase(Locale.ROOT);
        }
        return metric.isActive() ? "active" : "archived";
    }

    private String statusOfSignal(AgentOpsRawSignal signal) {
        return defaultString(signal.getStatus(), "active").toLowerCase(Locale.ROOT);
    }

    private String signalTypeOf(AgentOpsRawSignal signal) {
        return defaultString(signal.getSignalType(), "raw").toLowerCase(Locale.ROOT);
    }

    private String effectiveQualityStatus(
            AgentOpsRawSignal signal,
            List<RawSignalRegistryResponse.QualityWarningDto> warnings
    ) {
        String base = defaultString(signal.getQualityStatus(), "good").toLowerCase(Locale.ROOT);
        boolean hasCriticalWarning = warnings.stream().anyMatch(warning -> {
            String severity = normalizeSeverity(warning.severity());
            return "critical".equals(severity) || "high".equals(severity);
        });
        if ("critical".equals(base) || hasCriticalWarning) {
            return "critical";
        }
        if (!warnings.isEmpty() && ("good".equals(base) || "excellent".equals(base))) {
            return "good_with_warnings";
        }
        if (!warnings.isEmpty() || "attention".equals(base) || "warning".equals(base)) {
            return "attention";
        }
        return base;
    }

    private int qualityRank(AgentOpsRawSignal signal, RegistryMetadata metadata) {
        String status = effectiveQualityStatus(signal, signalWarnings(signal, metadata));
        return switch (status) {
            case "critical" -> 0;
            case "attention" -> 1;
            case "good_with_warnings" -> 2;
            case "good" -> 3;
            case "excellent" -> 4;
            default -> 5;
        };
    }

    private String qualityLabel(String status) {
        return switch (defaultString(status, "good").toLowerCase(Locale.ROOT)) {
            case "excellent" -> "Отлично";
            case "good_with_warnings" -> "Хорошо с предупреждениями";
            case "attention", "warning" -> "Требует внимания";
            case "critical" -> "Критично";
            default -> "Хорошо";
        };
    }

    private String metricImpactText(int usedInMetricsCount) {
        if (usedInMetricsCount <= 0) {
            return "Сигнал пока не используется в метриках";
        }
        return "Затрагивает метрик: " + usedInMetricsCount;
    }

    private String normalizeSeverity(String severity) {
        String value = defaultString(severity, "medium").toLowerCase(Locale.ROOT);
        if ("danger".equals(value)) {
            return "critical";
        }
        if ("warning".equals(value)) {
            return "medium";
        }
        return value;
    }

    private String normalizeRunStatus(String status) {
        String normalized = defaultString(status, "unknown").toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "success", "succeeded", "passed", "pass", "completed" -> "success";
            case "failed", "fail", "error" -> "failed";
            case "warning", "warn" -> "warning";
            case "running", "in_progress" -> "running";
            default -> normalized;
        };
    }

    private BigDecimal threshold(AgentOpsRawSignal signal, String key, BigDecimal fallback) {
        Object value = toMap(signal.getQualityThresholds()).get(key);
        BigDecimal parsed = bigDecimalValue(value);
        return parsed == null ? fallback : parsed;
    }

    private long thresholdLong(AgentOpsRawSignal signal, String key, long fallback) {
        Object value = toMap(signal.getQualityThresholds()).get(key);
        BigDecimal parsed = bigDecimalValue(value);
        return parsed == null ? fallback : parsed.longValue();
    }

    private BigDecimal defaultBigDecimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private String normalizeCode(String value) {
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }

    private BigDecimal bigDecimalValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        try {
            return new BigDecimal(value.toString());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private OffsetDateTime dateTimeValue(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value.toString());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    private void validateSignalRequest(SignalUpsertRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Signal request is required");
        }
        requireText(request.code(), "code");
        requireText(request.displayName(), "displayName");
        requireText(request.category(), "category");
        requireText(request.dataType(), "dataType");
        requireText(request.frequency(), "frequency");
        if (request.sourceId() == null) {
            throw new IllegalArgumentException("sourceId is required");
        }
        String signalType = defaultString(request.signalType(), "raw").toLowerCase(Locale.ROOT);
        if (!ALLOWED_SIGNAL_TYPES.contains(signalType)) {
            throw new IllegalArgumentException("Unsupported signal type: " + request.signalType());
        }
        String status = defaultString(request.status(), "active").toLowerCase(Locale.ROOT);
        if (!ALLOWED_SIGNAL_STATUSES.contains(status)) {
            throw new IllegalArgumentException("Unsupported signal status: " + request.status());
        }
        if ("derived".equals(signalType) && (request.formula() == null || request.formula().isBlank())) {
            throw new IllegalArgumentException("formula is required for derived signal");
        }
    }

    private void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
    }

    private Mono<Void> ensureSignalCodeAvailable(String code, UUID currentSignalId) {
        return rawSignalRepository.findByCode(code)
                .flatMap(existing -> {
                    if (currentSignalId != null && currentSignalId.equals(existing.getId())) {
                        return Mono.<Void>empty();
                    }
                    return Mono.error(new IllegalArgumentException("Signal code already exists: " + code));
                })
                .then();
    }

    private AgentOpsRawSignal applySignalRequest(
            AgentOpsRawSignal signal,
            SignalUpsertRequest request,
            String code,
            String changedBy
    ) {
        String signalType = defaultString(request.signalType(), "raw").toLowerCase(Locale.ROOT);
        String status = defaultString(request.status(), "active").toLowerCase(Locale.ROOT);
        signal.setCode(code);
        signal.setDisplayName(request.displayName().trim());
        signal.setCategory(request.category().trim());
        signal.setSignalType(signalType);
        signal.setStatus(status);
        signal.setSourceId(request.sourceId());
        signal.setDataType(request.dataType().trim());
        signal.setUnit(defaultString(request.unit(), signal.getUnit()));
        signal.setFrequency(request.frequency().trim());
        signal.setRequired(Boolean.TRUE.equals(request.required()));
        signal.setDescription(defaultString(request.description(), request.displayName().trim()));
        signal.setOwner(defaultString(request.owner(), "agentops"));
        signal.setDomains(jsonService.toJson(request.domains() == null ? List.of() : request.domains()));
        signal.setDerivedSignalCodes(jsonService.toJson(request.derivedSignalCodes() == null ? List.of() : request.derivedSignalCodes()));
        signal.setSourceSignalCodes(jsonService.toJson(request.sourceSignalCodes() == null ? List.of() : request.sourceSignalCodes()));
        if (signal.getSampleValues() == null) {
            signal.setSampleValues(jsonService.toJson(List.of()));
        }
        signal.setFormula("derived".equals(signalType) ? request.formula().trim() : defaultString(request.formula(), null));
        signal.setFormulaConfig(jsonService.toJson(request.formulaConfig() == null ? Map.of() : request.formulaConfig()));
        signal.setQualityThresholds(jsonService.toJson(request.qualityThresholds() == null ? defaultThresholds() : request.qualityThresholds()));
        applyObservedMetricDefaults(signal);
        signal.setChangedBy(changedBy);
        signal.setLastSeenAt(signal.getLastSeenAt() == null ? now() : signal.getLastSeenAt());
        signal.setUpdatedAt(now());
        return signal;
    }

    private void applyObservedMetricDefaults(AgentOpsRawSignal signal) {
        if (signal.getQualityStatus() == null || signal.getQualityStatus().isBlank()) {
            signal.setQualityStatus("good");
        }
        if (signal.getMissingRate() == null) {
            signal.setMissingRate(BigDecimal.ZERO);
        }
        if (signal.getDuplicateRate() == null) {
            signal.setDuplicateRate(BigDecimal.ZERO);
        }
    }

    private Map<String, Object> defaultThresholds() {
        return Map.of(
                "missingRateWarning", DEFAULT_MISSING_RATE_ATTENTION_THRESHOLD,
                "missingRateCritical", DEFAULT_MISSING_RATE_CRITICAL_THRESHOLD,
                "freshnessWarningSeconds", DEFAULT_FRESHNESS_ATTENTION_SECONDS,
                "freshnessCriticalSeconds", DEFAULT_FRESHNESS_CRITICAL_SECONDS,
                "volumeDeltaWarningPercent", DEFAULT_VOLUME_DELTA_ATTENTION_PERCENT
        );
    }

    private record RegistryMetadata(
            Map<UUID, List<AgentOpsRawSignalMetricLink>> linksBySignal,
            Map<String, List<AgentOpsSignalQualityEvent>> openEventsBySignalCode
    ) {

        List<AgentOpsSignalQualityEvent> eventsForSignal(AgentOpsRawSignal signal) {
            if (signal == null || signal.getCode() == null) {
                return List.of();
            }
            return openEventsBySignalCode.getOrDefault(signal.getCode().toLowerCase(Locale.ROOT), List.of());
        }
    }
}
