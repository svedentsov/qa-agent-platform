package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Map;

@Component
@Order(10)
@RequiredArgsConstructor
public class FormulaMetricValueCollector implements MetricValueCollector {

    private final MetricFormulaEvaluator evaluator;
    private final AgentOpsJsonService jsonService;

    @Override
    public String collectorType() {
        return "formula";
    }

    @Override
    public boolean supports(AgentOpsMetricDefinition metric) {
        return expression(metric) != null;
    }

    @Override
    public Mono<CollectedMetricValue> collect(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        String expression = expression(metric);
        BigDecimal value = evaluator.evaluate(expression, context.currentValues());
        if (value == null) {
            return Mono.just(CollectedMetricValue.missing(
                    metric.getCode(),
                    collectorType(),
                    "Formula variables are missing or expression is unsupported",
                    Map.of("expression", expression)
            ));
        }
        return Mono.just(new CollectedMetricValue(
                metric.getCode(),
                value,
                collectorType(),
                metric.getSourceConfidence(),
                null,
                Map.of("expression", expression, "variables", context.currentValues().keySet())
        ));
    }

    private String expression(AgentOpsMetricDefinition metric) {
        Map<String, Object> config = jsonService.toMap(metric.getFormulaConfig());
        Object expression = config.get("expression");
        if (expression instanceof String value && !value.isBlank() && !value.equals(metric.getCode())) {
            return value.trim();
        }
        return null;
    }
}
