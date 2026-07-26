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
                        context.runId(),
                        toOffset(context.periodStart()),
                        toOffset(context.periodEnd())
                )
                .next()
                .map(result -> mapResult(metric, result))
                .switchIfEmpty(Mono.just(CollectedMetricValue.missing(
                        metric.getCode(),
                        collectorType(),
                        "No persisted metric result found for source collector",
                        missingSourceMetadata(metric)
                )));
    }

    protected abstract List<String> supportedMarkers();

    private CollectedMetricValue mapResult(AgentOpsMetricDefinition metric, AgentOpsMetricResult result) {
        Map<String, Object> provenance = PersistedMetricResultProvenance.copyOf(result.getProvenance());
        sourceMetadata(metric).forEach(provenance::putIfAbsent);
        putIfPresent(provenance, "sourceMetricResultId", result.getId() == null ? null : result.getId().toString());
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

    private Map<String, Object> missingSourceMetadata(AgentOpsMetricDefinition metric) {
        Map<String, Object> provenance = sourceMetadata(metric);
        provenance.put("collectorTypes", List.of(collectorTypes()));
        return provenance;
    }

    private Map<String, Object> sourceMetadata(AgentOpsMetricDefinition metric) {
        Map<String, Object> provenance = new LinkedHashMap<>();
        putIfPresent(provenance, "sourceType", metric.getSourceType());
        putIfPresent(provenance, "signalSource", metric.getSignalSource());
        return provenance;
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

    private void putIfPresent(Map<String, Object> target, String key, String value) {
        String text = blankToNull(value);
        if (text != null) {
            target.put(key, text);
        }
    }

    private OffsetDateTime toOffset(java.time.Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
