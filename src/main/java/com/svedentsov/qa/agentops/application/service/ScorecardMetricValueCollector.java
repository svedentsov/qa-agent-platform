package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.Map;

@Component
@Order(90)
@RequiredArgsConstructor
public class ScorecardMetricValueCollector implements MetricValueCollector {

    private final AgentOpsMetricResultRepository metricResultRepository;

    @Override
    public String collectorType() {
        return "scorecard";
    }

    @Override
    public boolean supports(AgentOpsMetricDefinition metric) {
        return true;
    }

    @Override
    public Mono<CollectedMetricValue> collect(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        return metricResultRepository.findRecentByMetricCode(metric.getCode(), 1)
                .next()
                .map(result -> new CollectedMetricValue(
                        metric.getCode(),
                        result.getRawValue(),
                        collectorType(),
                        result.getSourceConfidence() == null ? BigDecimal.ONE : result.getSourceConfidence(),
                        null,
                        Map.of("sourceMetricResultId", result.getId() == null ? "" : result.getId().toString())
                ))
                .switchIfEmpty(Mono.just(CollectedMetricValue.missing(
                        metric.getCode(),
                        collectorType(),
                        "No previous metric result available",
                        Map.of("metricCode", metric.getCode())
                )));
    }
}
