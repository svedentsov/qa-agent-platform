package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.request.ScorecardCalculationRequest;
import com.svedentsov.qa.agentops.api.dto.response.WhatIfSimulationResponse;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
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
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsRunSignalValueRepository runSignalValueRepository;
    private final SourceDataCollectionService sourceDataCollectionService;
    private final SignalValueDerivationService signalValueDerivationService;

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

        return collectFromExactRun(rules, request, values, provenance)
                .then(metricDefinitionRepository.findAllById(metricIds)
                .collectMap(AgentOpsMetricDefinition::getId)
                .flatMap(definitions -> Flux.fromIterable(rules)
                        .concatMap(rule -> collectRule(modelVersionId, request, values, provenance, definitions, rule))
                        .then(Mono.just(new MetricCollectionOutcome(values, provenance)))));
    }

    private Mono<Void> collectFromExactRun(
            List<ScoringMetricRule> rules,
            ScorecardCalculationRequest request,
            Map<String, BigDecimal> values,
            Map<String, CollectedMetricValue> provenance
    ) {
        if (request.runId() == null) {
            return Mono.empty();
        }
        Mono<Map<String, BigDecimal>> persistedSignals = runSignalValueRepository
                .findByRunIdOrderByObservedAtAsc(request.runId())
                .filter(signal -> signal.getSignalCode() != null && signal.getNumericValue() != null)
                .collectMap(AgentOpsRunSignalValue::getSignalCode, AgentOpsRunSignalValue::getNumericValue)
                .defaultIfEmpty(Map.of());

        return runReadModelRepository.findRunById(request.runId(), request.projectId())
                .flatMap(run -> Mono.zip(
                                sourceDataCollectionService.collectNumericSignalValues(run),
                                persistedSignals
                        )
                        .flatMap(tuple -> {
                            Map<String, BigDecimal> signals = new LinkedHashMap<>(tuple.getT1());
                            signals.putAll(tuple.getT2());
                            // Raw-signal definitions use both provider terminology
                            // (prompt/completion) and catalog terminology
                            // (input/output). Expose both aliases from the exact run
                            // so per-run token formulas do not depend on which raw
                            // signal happens to be configured.
                            putIfAbsent(signals, "input_tokens", run.inputTokens());
                            putIfAbsent(signals, "prompt_tokens", run.inputTokens());
                            putIfAbsent(signals, "output_tokens", run.outputTokens());
                            putIfAbsent(signals, "completion_tokens", run.outputTokens());
                            putIfAbsent(signals, "total_tokens", run.totalTokens());
                            putIfAbsent(signals, "latency_ms", run.durationMs());
                            if (run.durationMs() != null) {
                                signals.putIfAbsent(
                                        "latency_sec",
                                        BigDecimal.valueOf(run.durationMs()).movePointLeft(3)
                                );
                            }
                            // The derivation scope is one exact persisted run. Per-run formulas
                            // therefore have an observed denominator of one, not a missing value.
                            signals.putIfAbsent("runs", BigDecimal.ONE);
                            signals.putIfAbsent("run_count", BigDecimal.ONE);
                            signals.putIfAbsent("total_runs", BigDecimal.ONE);
                            return signalValueDerivationService.derive(
                                    signals,
                                    Map.of(),
                                    values,
                                    rules,
                                    Map.of()
                            );
                        })
                        .doOnNext(derivation -> applyRunDerivation(
                                request.runId(),
                                values,
                                provenance,
                                derivation.metricMappings()
                        )))
                .then();
    }

    private void applyRunDerivation(
            UUID runId,
            Map<String, BigDecimal> values,
            Map<String, CollectedMetricValue> provenance,
            List<WhatIfSimulationResponse.MetricMappingDto> mappings
    ) {
        for (WhatIfSimulationResponse.MetricMappingDto mapping : mappings == null
                ? List.<WhatIfSimulationResponse.MetricMappingDto>of()
                : mappings) {
            if (mapping.metricCode() == null || mapping.metricCode().isBlank()) {
                continue;
            }
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("source", "agent_execution_history");
            details.put("runId", runId.toString());
            putIfPresent(details, "derivationSource", mapping.provenance() == null ? null : mapping.provenance().get("source"));
            putIfPresent(details, "signalCode", mapping.signalCode());
            putIfPresent(details, "signalRole", mapping.signalRole());
            putIfPresent(details, "formula", mapping.formula());
            if (mapping.sourceSignalCodes() != null && !mapping.sourceSignalCodes().isEmpty()) {
                details.put("sourceSignalCodes", mapping.sourceSignalCodes());
            }
            if (mapping.metricValue() != null) {
                if (!values.containsKey(mapping.metricCode())) {
                    values.put(mapping.metricCode(), mapping.metricValue());
                    provenance.put(mapping.metricCode(), new CollectedMetricValue(
                            mapping.metricCode(),
                            mapping.metricValue(),
                            "run_signal_derivation",
                            null,
                            null,
                            details
                    ));
                }
                continue;
            }
            provenance.putIfAbsent(mapping.metricCode(), CollectedMetricValue.missing(
                    mapping.metricCode(),
                    "run_signal_derivation",
                    mapping.missingReason() == null
                            ? "Metric could not be derived from the exact run signals"
                            : mapping.missingReason(),
                    details
            ));
        }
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
                request.runId(),
                modelVersionId,
                request.projectId(),
                request.agentName(),
                request.periodStart(),
                request.periodEnd(),
                values
        );
        return collectWithCollectors(metric, context)
                .doOnNext(collected -> {
                    if (collected.hasValue() || !provenance.containsKey(rule.metricCode())) {
                        provenance.put(rule.metricCode(), collected);
                    }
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
                .collectList()
                .map(results -> results.stream()
                        .filter(CollectedMetricValue::hasValue)
                        .findFirst()
                        .orElseGet(() -> results.stream()
                                .filter(result -> result.missingDataReason() != null)
                                .findFirst()
                                .orElseGet(() -> CollectedMetricValue.missing(
                                        metric.getCode(),
                                        "collector",
                                        "No collector supports this metric",
                                        Map.of("sourceType", metric.getSourceType() == null ? "" : metric.getSourceType())
                                ))));
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null && (!(value instanceof String text) || !text.isBlank())) {
            target.put(key, value);
        }
    }

    private void putIfAbsent(Map<String, BigDecimal> target, String key, Number value) {
        if (value != null) {
            target.putIfAbsent(key, new BigDecimal(value.toString()));
        }
    }
}
