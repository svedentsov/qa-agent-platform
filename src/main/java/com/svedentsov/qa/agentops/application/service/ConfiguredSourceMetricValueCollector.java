package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import lombok.RequiredArgsConstructor;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@RequiredArgsConstructor
abstract class ConfiguredSourceMetricValueCollector implements MetricValueCollector {

    private static final List<String> VALUE_KEYS = List.of("value", "defaultValue", "sampleValue", "mockValue");

    private final AgentOpsJsonService jsonService;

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
        Map<String, Object> config = jsonService.toMap(metric.getFormulaConfig());
        for (String key : VALUE_KEYS) {
            BigDecimal value = number(config.get(key));
            if (value != null) {
                return Mono.just(new CollectedMetricValue(
                        metric.getCode(),
                        value,
                        collectorType(),
                        metric.getSourceConfidence(),
                        null,
                        Map.of(
                                "sourceType", display(metric.getSourceType()),
                                "signalSource", display(metric.getSignalSource()),
                                "formulaConfigKey", key
                        )
                ));
            }
        }
        return Mono.just(CollectedMetricValue.missing(
                metric.getCode(),
                collectorType(),
                "No configured numeric value in formula_config",
                Map.of(
                        "sourceType", display(metric.getSourceType()),
                        "signalSource", display(metric.getSignalSource()),
                        "checkedKeys", VALUE_KEYS
                )
        ));
    }

    protected abstract List<String> supportedMarkers();

    private String normalized(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String display(String value) {
        return value == null || value.isBlank() ? "unknown" : value.trim();
    }

    private BigDecimal number(Object value) {
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return new BigDecimal(text.trim());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}
