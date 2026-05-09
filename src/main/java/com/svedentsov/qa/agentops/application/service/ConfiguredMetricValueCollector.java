package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.Map;

@Component
@Order(90)
public class ConfiguredMetricValueCollector implements MetricValueCollector {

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
        return Mono.just(CollectedMetricValue.missing(
                metric.getCode(),
                collectorType(),
                "Configured/manual metric has no runtime value; pass it in request.metricValues or persist it via a collectable source",
                Map.of(
                        "sourceType", valueOrUnknown(metric.getSourceType()),
                        "signalSource", valueOrUnknown(metric.getSignalSource())
                )
        ));
    }

    private String valueOrUnknown(String value) {
        return value == null || value.isBlank() ? "unknown" : value.trim();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
