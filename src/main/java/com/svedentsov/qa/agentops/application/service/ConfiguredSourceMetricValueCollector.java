package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.List;

@RequiredArgsConstructor
abstract class ConfiguredSourceMetricValueCollector implements MetricValueCollector {

    private final AgentOpsMetricResultRepository metricResultRepository;

    @Override
    public boolean supports(AgentOpsMetricDefinition metric) {
        String sourceType = normalized(metric.getSourceType());
        String signalSource = normalized(metric.getSignalSource());
        return supportedMarkers().stream()
                .map(this::normalized)
                .anyMatch(marker -> sourceType.contains(marker) || signalSource.contains(marker));
    }

    @Override
    public Mono<CollectedMetricValue> collect(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        return metricResultRepository.findLatestCollectableByCollectorTypes(
                        metric.getCode(),
                        collectorTypes(),
                        context.modelVersionId(),
                        context.projectId(),
                        blankToNull(context.agentName()),
                        toOffset(context.periodStart()),
                        toOffset(context.periodEnd())
                )
                .next()
                .map(result -> mapResult(metric, result))
                .switchIfEmpty(Mono.just(CollectedMetricValue.missing(
                        metric.getCode(),
                        collectorType(),
                        "No persisted metric result found for source collector",
                        Map.of(
                                "sourceType", display(metric.getSourceType()),
                                "signalSource", display(metric.getSignalSource()),
                                "collectorTypes", List.of(collectorTypes())
                        )
                )));
    }

    protected abstract List<String> supportedMarkers();

    private CollectedMetricValue mapResult(AgentOpsMetricDefinition metric, AgentOpsMetricResult result) {
        Map<String, Object> provenance = new LinkedHashMap<>();
        provenance.put("sourceType", display(metric.getSourceType()));
        provenance.put("signalSource", display(metric.getSignalSource()));
        provenance.put("sourceMetricResultId", result.getId() == null ? null : result.getId().toString());
        provenance.put("calculatedAt", result.getCalculatedAt());
        return new CollectedMetricValue(
                metric.getCode(),
                result.getRawValue(),
                collectorType(),
                result.getSourceConfidence() == null ? metric.getSourceConfidence() : result.getSourceConfidence(),
                null,
                provenance
        );
    }

    private String[] collectorTypes() {
        return supportedMarkers().stream()
                .map(this::normalized)
                .distinct()
                .toArray(String[]::new);
    }

    private String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String display(String value) {
        return value == null || value.isBlank() ? "unknown" : value.trim();
    }

    private OffsetDateTime toOffset(java.time.Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
