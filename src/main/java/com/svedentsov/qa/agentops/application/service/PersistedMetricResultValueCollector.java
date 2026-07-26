package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsMetricResultRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@Order(90)
@RequiredArgsConstructor
public class PersistedMetricResultValueCollector implements MetricValueCollector {

    private final AgentOpsMetricResultRepository metricResultRepository;

    @Override
    public String collectorType() {
        return "persisted_metric_result";
    }

    @Override
    public boolean supports(AgentOpsMetricDefinition metric) {
        return true;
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
                .map(result -> {
                    Map<String, Object> provenance = PersistedMetricResultProvenance.copyOf(result.getProvenance());
                    provenance.put(
                            "sourceMetricResultId",
                            result.getId() == null ? "" : result.getId().toString()
                    );
                    provenance.put("calculatedAt", result.getCalculatedAt());
                    return new CollectedMetricValue(
                            metric.getCode(),
                            result.getRawValue(),
                            collectorType(),
                            result.getSourceConfidence() == null ? BigDecimal.ONE : result.getSourceConfidence(),
                            null,
                            provenance
                    );
                })
                .switchIfEmpty(Mono.just(CollectedMetricValue.missing(
                        metric.getCode(),
                        collectorType(),
                        "No independent persisted metric result available for model, project, agent and period",
                        Map.of(
                                "metricCode", metric.getCode(),
                                "modelVersionId", context.modelVersionId() == null ? "" : context.modelVersionId().toString(),
                                "projectId", context.projectId() == null ? "" : context.projectId().toString(),
                                "agentName", context.agentName() == null ? "" : context.agentName()
                        )
                )));
    }

    private OffsetDateTime toOffset(java.time.Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
