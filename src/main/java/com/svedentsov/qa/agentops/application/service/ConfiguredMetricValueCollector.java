package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Component
@Order(90)
@RequiredArgsConstructor
public class ConfiguredMetricValueCollector implements MetricValueCollector {

    private static final List<String> VALUE_KEYS = List.of("value", "defaultValue", "sampleValue", "mockValue");

    private final AgentOpsJsonService jsonService;

    @Override
    public String collectorType() {
        return "configured";
    }

    @Override
    public boolean supports(AgentOpsMetricDefinition metric) {
        return true;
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
                        Map.of("sourceType", valueOrUnknown(metric.getSourceType()), "formulaConfigKey", key)
                ));
            }
        }
        return Mono.just(CollectedMetricValue.missing(
                metric.getCode(),
                collectorType(),
                "No configured numeric value in formula_config",
                Map.of("sourceType", valueOrUnknown(metric.getSourceType()), "checkedKeys", VALUE_KEYS)
        ));
    }

    private String valueOrUnknown(String value) {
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
