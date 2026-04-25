package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.SourceHealthResponse;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalQualityEvent;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSignalSource;
import com.svedentsov.qa.agentops.domain.sourcehealth.entity.AgentOpsSourceHealthSnapshot;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalQualityEventRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSignalSourceRepository;
import com.svedentsov.qa.agentops.domain.sourcehealth.repository.AgentOpsSourceHealthSnapshotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class SourceHealthService {

    private final AgentOpsSignalSourceRepository sourceRepository;
    private final AgentOpsSourceHealthSnapshotRepository snapshotRepository;
    private final AgentOpsSignalQualityEventRepository eventRepository;

    public Mono<SourceHealthResponse> getDashboard(UUID sourceId, boolean openOnly, int eventLimit) {
        Mono<List<AgentOpsSignalSource>> sourcesMono = sourceRepository.findByActiveTrueOrderByCodeAsc().collectList();
        Mono<List<SourceHealthResponse.SignalQualityEventDto>> eventsMono = eventRepository
                .findEvents(sourceId, openOnly, Math.max(eventLimit, 1))
                .map(this::mapEvent)
                .collectList();

        return sourcesMono.flatMap(sources -> {
            List<UUID> sourceIds = sources.stream().map(AgentOpsSignalSource::getId).toList();
            Mono<Map<UUID, AgentOpsSourceHealthSnapshot>> snapshotsMono = sourceIds.isEmpty()
                    ? Mono.just(Map.of())
                    : snapshotRepository.findLatestForSources(sourceIds.toArray(UUID[]::new))
                    .collectMap(AgentOpsSourceHealthSnapshot::getSourceId, Function.identity());

                    return snapshotsMono.zipWith(eventsMono)
                            .map(tuple -> {
                                Map<UUID, AgentOpsSourceHealthSnapshot> snapshots = tuple.getT1();
                                List<SourceHealthResponse.SourceHealthRowDto> rows = sources.stream()
                                        .map(source -> mapSource(source, snapshots.get(source.getId())))
                                        .toList();
                                return SourceHealthResponse.builder()
                                        .sources(rows)
                                        .events(tuple.getT2())
                                        .impactAnalysis(buildImpactAnalysis(sources, snapshots))
                                        .build();
                            });
        });
    }

    public Mono<Integer> recalculateSnapshots() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return sourceRepository.findByActiveTrueOrderByCodeAsc()
                .flatMap(source -> eventRepository.findEvents(source.getId(), true, 1000)
                        .collectList()
                        .map(events -> snapshotFromEvents(source, events, now))
                        .flatMap(snapshotRepository::save))
                .count()
                .map(Long::intValue);
    }

    private SourceHealthResponse.SourceHealthRowDto mapSource(
            AgentOpsSignalSource source,
            AgentOpsSourceHealthSnapshot snapshot
    ) {
        return SourceHealthResponse.SourceHealthRowDto.builder()
                .sourceId(source.getId())
                .code(source.getCode())
                .name(source.getName())
                .sourceType(source.getSourceType())
                .owner(source.getOwner())
                .schemaVersion(snapshot == null ? source.getSchemaVersion() : snapshot.getSchemaVersion())
                .healthScore(snapshot == null ? BigDecimal.valueOf(100) : snapshot.getHealthScore())
                .riskLevel(snapshot == null ? "low" : snapshot.getRiskLevel())
                .signalsCount(snapshot == null ? 0L : snapshot.getSignalsCount())
                .metricsUsedCount(snapshot == null ? 0 : snapshot.getMetricsUsedCount())
                .completenessPercent(snapshot == null ? BigDecimal.valueOf(100) : snapshot.getCompletenessPercent())
                .freshnessP95Seconds(snapshot == null ? null : snapshot.getFreshnessP95Seconds())
                .errorRatePercent(snapshot == null ? BigDecimal.ZERO : snapshot.getErrorRatePercent())
                .lastSyncAt(snapshot == null ? null : snapshot.getLastSyncAt())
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

    private AgentOpsSourceHealthSnapshot snapshotFromEvents(
            AgentOpsSignalSource source,
            List<AgentOpsSignalQualityEvent> events,
            OffsetDateTime now
    ) {
        long highSeverityEvents = events.stream()
                .filter(event -> {
                    String severity = event.getSeverity() == null ? "" : event.getSeverity().toLowerCase();
                    return severity.contains("critical") || severity.contains("high");
                })
                .count();
        BigDecimal healthScore = BigDecimal.valueOf(Math.max(0, 100 - events.size() * 5L - highSeverityEvents * 10L));
        return AgentOpsSourceHealthSnapshot.builder()
                .sourceId(source.getId())
                .periodStart(now.minusHours(24))
                .periodEnd(now)
                .signalsCount(0L)
                .metricsUsedCount(0)
                .completenessPercent(BigDecimal.valueOf(Math.max(0, 100 - events.size() * 3L)))
                .freshnessP95Seconds(events.isEmpty() ? BigDecimal.valueOf(60) : BigDecimal.valueOf(600 + events.size() * 60L))
                .errorRatePercent(BigDecimal.valueOf(events.size()))
                .driftLevel(events.isEmpty() ? "low" : "medium")
                .schemaVersion(source.getSchemaVersion())
                .lastSyncAt(now)
                .riskLevel(riskFromScore(healthScore))
                .healthScore(healthScore)
                .details(io.r2dbc.postgresql.codec.Json.of("{}"))
                .calculatedAt(now)
                .build();
    }

    private List<SourceHealthResponse.SourceImpactDto> buildImpactAnalysis(
            List<AgentOpsSignalSource> sources,
            Map<UUID, AgentOpsSourceHealthSnapshot> snapshots
    ) {
        return sources.stream()
                .map(source -> {
                    AgentOpsSourceHealthSnapshot snapshot = snapshots.get(source.getId());
                    String riskLevel = snapshot == null ? "low" : snapshot.getRiskLevel();
                    BigDecimal healthScore = snapshot == null ? BigDecimal.valueOf(100) : snapshot.getHealthScore();
                    return SourceHealthResponse.SourceImpactDto.builder()
                            .sourceId(source.getId())
                            .sourceCode(source.getCode())
                            .riskLevel(riskLevel)
                            .affectedMetricGroups(affectedGroups(source))
                            .affectedMetrics(affectedMetrics(source))
                            .confidenceDropPercent(BigDecimal.valueOf(100).subtract(healthScore == null ? BigDecimal.valueOf(100) : healthScore))
                            .verdictImpact(verdictImpact(riskLevel))
                            .build();
                })
                .toList();
    }

    private List<String> affectedGroups(AgentOpsSignalSource source) {
        String code = source.getCode() == null ? "" : source.getCode().toLowerCase();
        String type = source.getSourceType() == null ? "" : source.getSourceType().toLowerCase();
        if (code.contains("security") || type.contains("security")) {
            return List.of("safety", "compliance");
        }
        if (code.contains("billing") || code.contains("cost")) {
            return List.of("cost_efficiency");
        }
        if (code.contains("trace")) {
            return List.of("traceability", "reproducibility");
        }
        if (code.contains("review") || code.contains("feedback")) {
            return List.of("functional_quality", "safety");
        }
        return List.of("reliability", "performance");
    }

    private List<String> affectedMetrics(AgentOpsSignalSource source) {
        return affectedGroups(source).stream()
                .map(group -> switch (group) {
                    case "safety" -> "policy_compliance";
                    case "compliance" -> "traceability_completeness";
                    case "cost_efficiency" -> "cost_per_run";
                    case "traceability" -> "traceability_completeness";
                    case "reproducibility" -> "reproducibility";
                    case "functional_quality" -> "accuracy";
                    case "performance" -> "p95_latency";
                    default -> "success_rate";
                })
                .distinct()
                .toList();
    }

    private String verdictImpact(String riskLevel) {
        if (riskLevel == null) {
            return "none";
        }
        return switch (riskLevel.toLowerCase()) {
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
}
