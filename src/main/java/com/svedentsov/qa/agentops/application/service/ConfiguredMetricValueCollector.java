package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

@Component
@Order(90)
@RequiredArgsConstructor
public class ConfiguredMetricValueCollector implements MetricValueCollector {

    private final AgentOpsMetricResultRepository metricResultRepository;

    @Override
    public String collectorType() {
        return "configured";
    }

    @Override
    public boolean supports(AgentOpsMetricDefinition metric) {
        String sourceType = normalize(metric.getSourceType());
        String signalSource = normalize(metric.getSignalSource());
        return sourceType.contains("configured")
                || sourceType.contains("manual")
                || signalSource.contains("configured")
                || signalSource.contains("manual");
    }

    @Override
    public Mono<CollectedMetricValue> collect(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        return metricResultRepository.findLatestCollectable(
                        metric.getCode(),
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
                        "Configured/manual metric has no persisted runtime value; pass it in request.metricValues or persist it via a collectable source",
                        sourceMetadata(metric)
                )));
    }

    private CollectedMetricValue mapResult(AgentOpsMetricDefinition metric, AgentOpsMetricResult result) {
        Map<String, Object> provenance = PersistedMetricResultProvenance.copyOf(result.getProvenance());
        sourceMetadata(metric).forEach(provenance::putIfAbsent);
        putIfPresent(provenance, "sourceMetricResultId", result.getId() == null ? null : result.getId().toString());
        putIfPresent(provenance, "collectorType", result.getCollectorType());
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

    private Map<String, Object> sourceMetadata(AgentOpsMetricDefinition metric) {
        Map<String, Object> provenance = new LinkedHashMap<>();
        putIfPresent(provenance, "sourceType", metric.getSourceType());
        putIfPresent(provenance, "signalSource", metric.getSignalSource());
        return provenance;
    }

    private void putIfPresent(Map<String, Object> target, String key, String value) {
        String text = blankToNull(value);
        if (text != null) {
            target.put(key, text);
        }
    }

    private java.time.OffsetDateTime toOffset(java.time.Instant instant) {
        return instant == null ? null : java.time.OffsetDateTime.ofInstant(instant, java.time.ZoneOffset.UTC);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
