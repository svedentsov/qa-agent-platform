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
        return formula(metric) != null;
    }

    @Override
    public Mono<CollectedMetricValue> collect(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        FormulaSpec formula = formula(metric);
        MetricFormulaEvaluator.FormulaEvaluationResult result = evaluator.evaluateConfigured(
                formula.expression(),
                formula.config(),
                context.currentValues()
        );
        if (!result.hasValue()) {
            return Mono.just(CollectedMetricValue.missing(
                    metric.getCode(),
                    collectorType(),
                    result.missingReason(),
                    Map.of(
                            "expression", formula.expression(),
                            "operator", formula.config().getOrDefault("operator", "")
                    )
            ));
        }
        return Mono.just(new CollectedMetricValue(
                metric.getCode(),
                result.value(),
                collectorType(),
                metric.getSourceConfidence(),
                null,
                Map.of(
                        "expression", formula.expression(),
                        "operator", formula.config().getOrDefault("operator", ""),
                        "variables", context.currentValues().keySet()
                )
        ));
    }

    private FormulaSpec formula(AgentOpsMetricDefinition metric) {
        Map<String, Object> config = jsonService.toMap(metric.getFormulaConfig());
        Object expression = config.get("expression");
        String value = expression instanceof String text ? text.trim() : null;
        if (value == null || value.isBlank()) {
            value = metric.getFormula() == null ? null : metric.getFormula().trim();
        }
        if (value == null || value.isBlank() || value.equalsIgnoreCase(metric.getCode())) {
            return null;
        }
        return new FormulaSpec(value, config);
    }

    private record FormulaSpec(String expression, Map<String, Object> config) {
    }
}
