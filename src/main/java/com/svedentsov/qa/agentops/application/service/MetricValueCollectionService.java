package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringMetricRule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MetricValueCollectionService {

    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final List<MetricValueCollector> collectors;

    public Mono<MetricCollectionOutcome> collect(
            UUID modelVersionId,
            List<ScoringMetricRule> rules,
            ScorecardCalculationRequest request
    ) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        if (request.metricValues() != null) {
            values.putAll(request.metricValues());
        }
        Map<String, CollectedMetricValue> provenance = new LinkedHashMap<>();
        values.forEach((metricCode, value) -> provenance.put(metricCode, new CollectedMetricValue(
                metricCode,
                value,
                "provided",
                BigDecimal.ONE,
                null,
                Map.of("source", "request.metricValues")
        )));

        if (Boolean.FALSE.equals(request.collectMissingValues())) {
            return Mono.just(new MetricCollectionOutcome(values, provenance));
        }

        List<UUID> metricIds = rules.stream()
                .map(ScoringMetricRule::metricId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();

        return metricDefinitionRepository.findAllById(metricIds)
                .collectMap(AgentOpsMetricDefinition::getId)
                .flatMap(definitions -> Flux.fromIterable(rules)
                        .concatMap(rule -> collectRule(modelVersionId, request, values, provenance, definitions, rule))
                        .then(Mono.just(new MetricCollectionOutcome(values, provenance))));
    }

    private Mono<Void> collectRule(
            UUID modelVersionId,
            ScorecardCalculationRequest request,
            Map<String, BigDecimal> values,
            Map<String, CollectedMetricValue> provenance,
            Map<UUID, AgentOpsMetricDefinition> definitions,
            ScoringMetricRule rule
    ) {
        if (values.containsKey(rule.metricCode())) {
            return Mono.empty();
        }
        AgentOpsMetricDefinition metric = definitions.get(rule.metricId());
        if (metric == null) {
            provenance.put(rule.metricCode(), CollectedMetricValue.missing(
                    rule.metricCode(),
                    "catalog",
                    "Metric definition was not found for scoring rule",
                    Map.of("metricId", rule.metricId() == null ? "" : rule.metricId().toString())
            ));
            return Mono.empty();
        }
        MetricCollectionContext context = new MetricCollectionContext(
                modelVersionId,
                request.projectId(),
                request.agentName(),
                request.periodStart(),
                request.periodEnd(),
                values
        );
        return collectWithCollectors(metric, context)
                .doOnNext(collected -> {
                    provenance.put(rule.metricCode(), collected);
                    if (collected.hasValue()) {
                        values.put(rule.metricCode(), collected.value());
                    }
                })
                .then();
    }

    private Mono<CollectedMetricValue> collectWithCollectors(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        return Flux.fromIterable(collectors)
                .filter(collector -> collector.supports(metric))
                .concatMap(collector -> collector.collect(metric, context))
                .filter(CollectedMetricValue::hasValue)
                .next()
                .switchIfEmpty(Mono.defer(() -> missingFromCollectors(metric, context)));
    }

    private Mono<CollectedMetricValue> missingFromCollectors(AgentOpsMetricDefinition metric, MetricCollectionContext context) {
        return Flux.fromIterable(collectors)
                .filter(collector -> collector.supports(metric))
                .concatMap(collector -> collector.collect(metric, context))
                .last(CollectedMetricValue.missing(
                        metric.getCode(),
                        "collector",
                        "No collector supports this metric",
                        Map.of("sourceType", metric.getSourceType() == null ? "" : metric.getSourceType())
                ));
    }
}
