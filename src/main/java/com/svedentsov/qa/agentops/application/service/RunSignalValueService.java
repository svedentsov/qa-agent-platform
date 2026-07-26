package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalMetricMappingResponse;
import com.svedentsov.qa.agentops.domain.lineage.entity.AgentOpsRunLineageEvent;
import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import com.svedentsov.qa.agentops.domain.metriccatalog.repository.AgentOpsMetricDefinitionRepository;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import com.svedentsov.qa.agentops.domain.runinspector.entity.AgentOpsRunSignalValue;
import com.svedentsov.qa.agentops.domain.runinspector.repository.AgentOpsRunSignalValueRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class RunSignalValueService {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final AgentOpsRunSignalValueRepository runSignalValueRepository;
    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsMetricDefinitionRepository metricDefinitionRepository;
    private final AgentOpsJsonService jsonService;
    private final SourceDataCollectionService sourceDataCollectionService;

    public Mono<List<RunInspectorResponse.SignalValueDto>> getSignalValues(
            UUID runId,
            UUID scorecardId,
            Optional<AgentRunReadModel> run,
            List<AgentOpsMetricResult> metricResults,
            List<AgentOpsRunLineageEvent> lineageEvents,
            SignalMetricMappingResponse mappings
    ) {
        Mono<Map<String, AgentOpsRawSignal>> catalogMono = rawSignalRepository.findAllByOrderByCodeAsc()
                .collectMap(signal -> normalize(signal.getCode()), Function.identity());
        Mono<Map<String, AgentOpsMetricDefinition>> metricCatalogMono = metricDefinitionRepository.findAllByOrderByCodeAsc()
                .collectMap(metric -> normalize(metric.getCode()), Function.identity());
        Mono<List<AgentOpsRunSignalValue>> persistedMono = runSignalValueRepository.findByRunIdOrderByObservedAtAsc(runId)
                .collectList();
        Mono<Map<String, BigDecimal>> collectedNumericMono = run
                .map(sourceDataCollectionService::collectNumericSignalValues)
                .orElseGet(() -> Mono.just(Map.of()));

        return Mono.zip(catalogMono, metricCatalogMono, persistedMono, collectedNumericMono)
                .map(tuple -> {
                    Map<String, AgentOpsRawSignal> catalog = tuple.getT1();
                    Map<String, AgentOpsMetricDefinition> metricCatalog = tuple.getT2();
                    List<AgentOpsRunSignalValue> persisted = tuple.getT3();
                    Map<String, BigDecimal> collectedNumeric = tuple.getT4();
                    List<RunInspectorResponse.SignalValueDto> derived = deriveFromAvailableRunData(
                            runId,
                            scorecardId,
                            run,
                            metricResults,
                            lineageEvents,
                            mappings,
                            catalog,
                            metricCatalog,
                            collectedNumeric
                    );
                    if (persisted.isEmpty()) {
                        return derived;
                    }
                    return mergePersistedAndDerived(persisted, derived, catalog);
                });
    }

    private RunInspectorResponse.SignalValueDto mapPersisted(AgentOpsRunSignalValue signal, AgentOpsRawSignal catalog) {
        List<String> metricCodes = jsonService.read(signal.getUsedMetricCodes(), STRING_LIST, List.of());
        Map<String, Object> valuePayload = safeMap(signal.getValue());
        Object value = valuePayload.containsKey("value") ? valuePayload.get("value") : valuePayload;
        return RunInspectorResponse.SignalValueDto.builder()
                .id(signal.getId())
                .code(signal.getSignalCode())
                .displayName(displayName(catalog, signal.getSignalCode()))
                .signalType(signal.getSignalType())
                .value(value)
                .numericValue(signal.getNumericValue())
                .unit(firstNonBlank(signal.getUnit(), catalog == null ? null : catalog.getUnit()))
                .source(firstNonBlank(signal.getSource(), catalog == null || catalog.getSourceId() == null ? null : catalog.getSourceId().toString()))
                .observedAt(signal.getObservedAt())
                .qualityStatus(firstNonBlank(signal.getQualityStatus(), catalog == null ? null : catalog.getQualityStatus()))
                .usedMetricCodes(metricCodes)
                .formula(firstNonBlank(signal.getFormula(), catalog == null ? null : catalog.getFormula()))
                .qualityThresholds(safeMap(catalog == null ? null : catalog.getQualityThresholds()))
                .provenance(safeMap(signal.getProvenance()))
                .build();
    }

    private List<RunInspectorResponse.SignalValueDto> mergePersistedAndDerived(
            List<AgentOpsRunSignalValue> persisted,
            List<RunInspectorResponse.SignalValueDto> derived,
            Map<String, AgentOpsRawSignal> catalog
    ) {
        Map<String, RunInspectorResponse.SignalValueDto> merged = new LinkedHashMap<>();
        for (RunInspectorResponse.SignalValueDto signal : derived == null ? List.<RunInspectorResponse.SignalValueDto>of() : derived) {
            merged.put(signalKey(signal.signalType(), signal.code()), signal);
        }
        for (AgentOpsRunSignalValue signal : persisted == null ? List.<AgentOpsRunSignalValue>of() : persisted) {
            RunInspectorResponse.SignalValueDto dto = mapPersisted(signal, catalog.get(normalize(signal.getSignalCode())));
            merged.put(signalKey(dto.signalType(), dto.code()), dto);
        }
        return merged.values().stream()
                .sorted((left, right) -> {
                    int type = typeRank(left.signalType()) - typeRank(right.signalType());
                    return type != 0 ? type : normalize(left.code()).compareTo(normalize(right.code()));
                })
                .toList();
    }

    private List<RunInspectorResponse.SignalValueDto> deriveFromAvailableRunData(
            UUID runId,
            UUID scorecardId,
            Optional<AgentRunReadModel> run,
            List<AgentOpsMetricResult> metricResults,
            List<AgentOpsRunLineageEvent> lineageEvents,
            SignalMetricMappingResponse mappings,
            Map<String, AgentOpsRawSignal> catalog,
            Map<String, AgentOpsMetricDefinition> metricCatalog,
            Map<String, BigDecimal> collectedNumeric
    ) {
        Map<String, MutableSignal> signals = new LinkedHashMap<>();
        addRunReadModelSignals(signals, run, catalog);
        addCollectedNumericSignals(signals, collectedNumeric, catalog);
        addMetricSignals(signals, scorecardId, metricResults, catalog, metricCatalog);
        addLineageSignals(signals, lineageEvents, catalog);
        addMappingHints(signals, mappings);

        OffsetDateTime fallbackTime = run.map(AgentRunReadModel::startedAt).orElse(null);
        return signals.values().stream()
                .map(signal -> signal.toDto(runId, scorecardId, fallbackTime))
                .sorted((left, right) -> {
                    int type = typeRank(left.signalType()) - typeRank(right.signalType());
                    return type != 0 ? type : left.code().compareToIgnoreCase(right.code());
                })
                .toList();
    }

    private void addCollectedNumericSignals(
            Map<String, MutableSignal> signals,
            Map<String, BigDecimal> collectedNumeric,
            Map<String, AgentOpsRawSignal> catalog
    ) {
        for (Map.Entry<String, BigDecimal> entry : (
                collectedNumeric == null ? Map.<String, BigDecimal>of() : collectedNumeric
        ).entrySet()) {
            AgentOpsRawSignal definition = catalog.get(normalize(entry.getKey()));
            if (definition == null || entry.getValue() == null) {
                continue;
            }
            Map<String, Object> provenance = new LinkedHashMap<>();
            provenance.put("source", "exact_run_catalog_binding");
            if (definition.getQualityStatus() != null && !definition.getQualityStatus().isBlank()) {
                provenance.put("catalogQualityStatus", definition.getQualityStatus());
            }
            addSignal(
                    signals,
                    catalog,
                    definition.getCode(),
                    firstNonBlank(definition.getSignalType(), "raw"),
                    entry.getValue(),
                    entry.getValue(),
                    definition.getUnit(),
                    definition.getSourceId() == null ? null : definition.getSourceId().toString(),
                    "high",
                    jsonService.toStringList(definition.getDerivedSignalCodes()),
                    definition.getFormula(),
                    provenance
            );
        }
    }

    private void addRunReadModelSignals(
            Map<String, MutableSignal> signals,
            Optional<AgentRunReadModel> run,
            Map<String, AgentOpsRawSignal> catalog
    ) {
        if (run.isEmpty()) {
            return;
        }
        AgentRunReadModel model = run.get();
        Map<String, Object> input = safeMap(model.inputPayload());
        Map<String, Object> output = safeMap(model.outputResult());
        Map<String, Object> merged = new LinkedHashMap<>(input);
        merged.putAll(output);

        Object prompt = firstObject(input, "prompt", "messages", "request", "userMessage", "user_message", "input");
        if (prompt == null && !input.isEmpty()) {
            prompt = input;
        }
        addSignal(signals, catalog, "prompt", "raw", prompt, null, "json",
                "prompt_logs", "high", List.of("context_completeness"), null, Map.of("source", "input_payload"));

        Object response = firstObject(output, "response", "answer", "content", "message", "text", "output");
        if (response == null && !output.isEmpty()) {
            response = output;
        }
        addSignal(signals, catalog, "response", "raw", response, null, "json",
                "model_response", "high", List.of("usefulness"), null, Map.of("source", "output_result"));

        addSignal(signals, catalog, "response_time", "raw", model.durationMs(), number(model.durationMs()), "ms",
                "agent_execution_history", "high", null, null, Map.of("source", "duration_ms"));
        addSignal(signals, catalog, "latency_ms", "raw", model.durationMs(), number(model.durationMs()), "ms",
                "agent_execution_history", "high", null, null, Map.of("source", "duration_ms"));
        addSignal(signals, catalog, "input_tokens", "raw", model.inputTokens(), number(model.inputTokens()), "tokens",
                "agent_execution_history", "high", null, null, Map.of("source", "input_tokens"));
        addSignal(signals, catalog, "prompt_tokens", "raw", model.inputTokens(), number(model.inputTokens()), "tokens",
                "agent_execution_history", "high", null, null, Map.of("source", "input_tokens"));
        addSignal(signals, catalog, "output_tokens", "raw", model.outputTokens(), number(model.outputTokens()), "tokens",
                "agent_execution_history", "high", null, null, Map.of("source", "output_tokens"));
        addSignal(signals, catalog, "completion_tokens", "raw", model.outputTokens(), number(model.outputTokens()), "tokens",
                "agent_execution_history", "high", null, null, Map.of("source", "output_tokens"));
        addSignal(signals, catalog, "total_tokens", "raw", model.totalTokens(), number(model.totalTokens()), "tokens",
                "agent_execution_history", "high", null, null, Map.of("source", "total_tokens"));
        Map<String, Object> tokenUsage = tokenUsage(model);
        addSignal(signals, catalog, "token_usage", "raw", tokenUsage.isEmpty() ? null : tokenUsage, number(model.totalTokens()), "json",
                "llm_telemetry", "high", List.of("cost"), null, Map.of("source", "agent_execution_history"));
        addSignal(signals, catalog, "cost_usd", "raw", model.costUsd(), number(model.costUsd()), "USD",
                "agent_execution_history", "high", null, null, Map.of("source", "cost_usd"));
        addSignal(signals, catalog, "cost_per_run", "raw", model.costUsd(), number(model.costUsd()), "USD",
                "agent_execution_history", "high", null, null, Map.of("source", "cost_usd"));
        addSignal(signals, catalog, "total_cost_usd", "raw", model.costUsd(), number(model.costUsd()), "USD",
                "agent_execution_history", "high", null, null, Map.of("source", "cost_usd"));

        Object confidence = firstObject(merged,
                "confidence_score", "confidenceScore", "confidence", "selfEvaluationConfidence", "self_evaluation_confidence");
        if (confidence != null) {
            addSignal(signals, catalog, "confidence_score", "raw", confidence, number(confidence), "score",
                    "agent_execution_history", "high", List.of("confidence"), null, Map.of("source", "payload"));
        }

        Object toolCallsValue = firstObject(merged,
                "tool_calls_count", "toolCallsCount", "toolCallCount", "tool_calls", "toolCalls");
        Object toolCalls = toolCallsValue;
        if (toolCalls instanceof Collection<?> collection) {
            toolCalls = collection.size();
        }
        addSignal(signals, catalog, "tool_calls", "raw", toolCallsValue, number(toolCalls), "json",
                "tool_execution_traces", "high", List.of("tool_efficiency"), null, Map.of("source", "payload"));
        if (toolCalls != null) {
            addSignal(signals, catalog, "tool_calls_count", "raw", toolCalls, number(toolCalls), "count",
                    "agent_execution_history", "high", List.of("tool_efficiency"), null, Map.of("source", "payload"));
            addSignal(signals, catalog, "tool_call_count", "raw", toolCalls, number(toolCalls), "count",
                    "agent_execution_history", "high", List.of("tool_efficiency"), null, Map.of("source", "payload"));
        }

        addPayloadSignal(signals, catalog, merged, "tool_results", "json");
        addPayloadSignal(signals, catalog, merged, "citations", "json");
        addPayloadSignal(signals, catalog, merged, "requirement_links", "json");
        addPayloadSignal(signals, catalog, merged, "reviewer_flags", "json");
        addPayloadSignal(signals, catalog, merged, "guardrail_results", "json");
        addPayloadSignal(signals, catalog, merged, "structured_output", "bool");
        addPayloadSignal(signals, catalog, merged, "long_answer", "bool");
        addPayloadSignal(signals, catalog, merged, "language", "string");
        addPayloadSignal(signals, catalog, merged, "intent", "string");
        addPayloadSignal(signals, catalog, merged, "routing_decision", "string");
        addPayloadSignal(signals, catalog, merged, "user_sentiment", "string");
        addPayloadSignal(signals, catalog, merged, "session_id", "string");
        addPayloadSignal(signals, catalog, merged, "customer_tier", "string");
        addPayloadSignal(signals, catalog, merged, "ab_test_bucket", "string");
        addPayloadSignal(signals, catalog, merged, "citation_count", "count");
        addPayloadSignal(signals, catalog, merged, "answer_claim_count", "count");
        addPayloadSignal(signals, catalog, merged, "tool_error_count", "count");
        addPayloadSignal(signals, catalog, merged, "reviewer_decision", "enum");
        addPayloadSignal(signals, catalog, merged, "requirement_link_count", "count");
        addPayloadSignal(signals, catalog, merged, "baseline_diff_score", "score");

        Object resolution = firstObject(merged,
                "resolution_status", "resolutionStatus", "status", "verdict");
        if (resolution == null) {
            resolution = firstNonBlank(model.verdict(), model.status());
        }
        if (resolution != null) {
            addSignal(signals, catalog, "resolution_status", "raw", resolution, null, "enum",
                    "agent_execution_history", qualityFromStatus(String.valueOf(resolution)), List.of("resolution_rate"), null, Map.of("source", "payload"));
        }
    }

    private Map<String, Object> tokenUsage(AgentRunReadModel model) {
        Map<String, Object> value = new LinkedHashMap<>();
        if (model.inputTokens() != null) {
            value.put("prompt_tokens", model.inputTokens());
        }
        if (model.outputTokens() != null) {
            value.put("completion_tokens", model.outputTokens());
        }
        if (model.totalTokens() != null) {
            value.put("total_tokens", model.totalTokens());
        }
        return value;
    }

    private void addPayloadSignal(
            Map<String, MutableSignal> signals,
            Map<String, AgentOpsRawSignal> catalog,
            Map<String, Object> payload,
            String signalCode,
            String unit
    ) {
        Object value = firstObject(payload, signalCode, snakeToCamel(signalCode));
        if (value != null) {
            addSignal(signals, catalog, signalCode, "raw", value, number(value), unit,
                    "agent_execution_history", "high", null, null, Map.of("source", "payload"));
        }
    }

    private void addMappingHints(
            Map<String, MutableSignal> signals,
            SignalMetricMappingResponse mappings
    ) {
        if (mappings == null || mappings.items() == null) {
            return;
        }
        for (SignalMetricMappingResponse.SignalMetricMappingRowDto mapping : mappings.items()) {
            String metricCode = mapping.finalMetric() == null ? null : mapping.finalMetric().code();
            if (mapping.rawSignals() != null) {
                for (SignalMetricMappingResponse.SignalNodeDto raw : mapping.rawSignals()) {
                    if (raw != null && raw.code() != null) {
                        MutableSignal signal = signals.get(signalKey("raw", raw.code()));
                        if (signal == null) {
                            continue;
                        }
                        signal.displayName = firstNonBlank(raw.displayName(), signal.displayName);
                        signal.unit = firstNonBlank(raw.unit(), signal.unit);
                        signal.qualityStatus = firstNonBlank(raw.status(), signal.qualityStatus);
                        signal.addMetric(metricCode);
                    }
                }
            }
            if (mapping.derivedSignal() != null && mapping.derivedSignal().code() != null) {
                MutableSignal signal = signals.get(signalKey("derived", mapping.derivedSignal().code()));
                if (signal == null) {
                    continue;
                }
                signal.displayName = firstNonBlank(mapping.derivedSignal().displayName(), signal.displayName);
                signal.unit = firstNonBlank(mapping.derivedSignal().unit(), signal.unit);
                signal.formula = firstNonBlank(mapping.formula(), signal.formula);
                signal.addMetric(metricCode);
            }
        }
    }

    private void addMetricSignals(
            Map<String, MutableSignal> signals,
            UUID scorecardId,
            List<AgentOpsMetricResult> metricResults,
            Map<String, AgentOpsRawSignal> catalog,
            Map<String, AgentOpsMetricDefinition> metricCatalog
    ) {
        for (AgentOpsMetricResult result : safeList(metricResults)) {
            Map<String, Object> provenance = safeMap(result.getProvenance());
            String rawSignalCode = firstText(provenance, "rawSignalCode", "sourceSignalCode", null, null);
            Object rawValue = firstObject(provenance, "rawValue", "signalValue", "sourceValue");
            if (rawSignalCode != null && rawValue != null) {
                addSignal(signals, catalog, rawSignalCode, "raw", rawValue, number(rawValue), null,
                        firstText(provenance, "source", "sourceObjectType", "collectorType", result.getCollectorType()),
                        qualityFromStatus(result.getStatus()), List.of(result.getMetricCode()), null, provenance);
            }

            String derivedSignalCode = firstText(provenance, "derivedSignalCode", "metricCode", null, result.getMetricCode());
            addSignal(signals, catalog, derivedSignalCode, "derived", result.getRawValue(), result.getRawValue(),
                    metricUnit(result, metricCatalog), result.getCollectorType(), qualityFromStatus(result.getStatus()), List.of(result.getMetricCode()),
                    firstText(provenance, "transformationRule", "expression", "formula", null),
                    provenanceWithScorecard(provenance, scorecardId));
        }
    }

    private void addLineageSignals(
            Map<String, MutableSignal> signals,
            List<AgentOpsRunLineageEvent> lineageEvents,
            Map<String, AgentOpsRawSignal> catalog
    ) {
        for (AgentOpsRunLineageEvent event : safeListLineage(lineageEvents)) {
            Map<String, Object> payload = safeMap(event.getPayload());
            if (event.getRawSignalCode() != null) {
                AgentOpsRawSignal catalogSignal = catalog.get(normalize(event.getRawSignalCode()));
                boolean catalogMarksAsDerived = catalogSignal != null
                        && "derived".equalsIgnoreCase(catalogSignal.getSignalType());
                if (!catalogMarksAsDerived) {
                    Object value = rawValue(event.getRawValue());
                    addSignal(signals, catalog, event.getRawSignalCode(), "raw", value, number(value), null,
                            firstText(payload, "source", "collectorType", "eventType", event.getEventType()),
                            qualityFromStatus(event.getEventStatus()), List.of(event.getMetricCode()), null, payload);
                }
            }
            if (event.getDerivedSignalCode() != null) {
                addSignal(signals, catalog, event.getDerivedSignalCode(), "derived", event.getDerivedValue(), event.getDerivedValue(), null,
                        firstText(payload, "source", "collectorType", "eventType", event.getEventType()),
                        qualityFromStatus(event.getEventStatus()), List.of(event.getMetricCode()), event.getTransformationRule(), payload);
            }
        }
    }

    private void addSignal(
            Map<String, MutableSignal> signals,
            Map<String, AgentOpsRawSignal> catalog,
            String code,
            String signalType,
            Object value,
            BigDecimal numericValue,
            String unit,
            String source,
            String qualityStatus,
            List<String> metricCodes,
            String formula,
            Map<String, Object> provenance
    ) {
        if (code == null || code.isBlank() || value == null) {
            return;
        }
        MutableSignal signal = ensure(signals, code, signalType, catalog);
        signal.value = signal.value == null ? value : signal.value;
        signal.numericValue = signal.numericValue == null ? numericValue : signal.numericValue;
        signal.unit = firstNonBlank(signal.unit, unit);
        signal.source = firstNonBlank(signal.source, source);
        signal.qualityStatus = bestQuality(signal.qualityStatus, qualityStatus);
        signal.formula = firstNonBlank(signal.formula, formula);
        signal.provenance.putAll(provenance == null ? Map.of() : provenance);
        signal.addMetrics(metricCodes);
    }

    private MutableSignal ensure(Map<String, MutableSignal> signals, String code, String signalType, Map<String, AgentOpsRawSignal> catalog) {
        AgentOpsRawSignal catalogSignal = catalog.get(normalize(code));
        String resolvedSignalType = firstNonBlank(
                catalogSignal == null ? null : catalogSignal.getSignalType(),
                signalType,
                "raw"
        );
        String key = normalize(resolvedSignalType) + ":" + normalize(code);
        return signals.computeIfAbsent(key, ignored -> {
            MutableSignal signal = new MutableSignal();
            signal.code = code;
            signal.signalType = resolvedSignalType;
            signal.displayName = displayName(catalogSignal, code);
            signal.unit = catalogSignal == null ? null : catalogSignal.getUnit();
            signal.source = catalogSignal == null || catalogSignal.getSourceId() == null ? null : catalogSignal.getSourceId().toString();
            signal.qualityStatus = catalogSignal == null ? null : firstNonBlank(catalogSignal.getQualityStatus());
            signal.formula = catalogSignal == null ? null : catalogSignal.getFormula();
            signal.qualityThresholds.putAll(safeMap(catalogSignal == null ? null : catalogSignal.getQualityThresholds()));
            return signal;
        });
    }

    private Map<String, Object> provenanceWithScorecard(Map<String, Object> provenance, UUID scorecardId) {
        Map<String, Object> result = new LinkedHashMap<>(provenance == null ? Map.of() : provenance);
        if (scorecardId != null) {
            result.put("scorecardId", scorecardId.toString());
        }
        return result;
    }

    private Object rawValue(Json rawValue) {
        Map<String, Object> payload = safeMap(rawValue);
        if (payload.containsKey("value")) {
            return payload.get("value");
        }
        return payload.isEmpty() ? null : payload;
    }

    private String metricUnit(
            AgentOpsMetricResult result,
            Map<String, AgentOpsMetricDefinition> metricCatalog
    ) {
        if (result == null || result.getMetricCode() == null) {
            return null;
        }
        String code = result.getMetricCode().toLowerCase(Locale.ROOT);
        AgentOpsMetricDefinition definition = metricCatalog == null ? null : metricCatalog.get(normalize(code));
        if (definition != null && definition.getUnit() != null && !definition.getUnit().isBlank()) {
            return definition.getUnit();
        }
        if (code.endsWith("_sec") || code.endsWith("_seconds")) {
            return "sec";
        }
        if (code.endsWith("_ms") || code.contains("time_ms") || code.contains("latency_ms")) {
            return "ms";
        }
        if (code.endsWith("_usd") || code.contains("cost")) {
            return "usd";
        }
        return null;
    }

    private Object firstObject(Map<String, Object> values, Object fallback, String... keys) {
        Object value = firstObject(values, keys);
        return value == null ? fallback : value;
    }

    private Object firstObject(Map<String, Object> values, String... keys) {
        if (values == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && values.containsKey(key) && values.get(key) != null) {
                return values.get(key);
            }
        }
        return null;
    }

    private String firstText(Map<String, Object> values, String key1, String key2, String key3, String fallback) {
        Object value = firstObject(values, key1, key2, key3);
        return value == null || value.toString().isBlank() ? fallback : value.toString();
    }

    private BigDecimal number(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        try {
            return new BigDecimal(value.toString().replace(",", "").trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String bestQuality(String current, String candidate) {
        if (current == null || current.isBlank() || "unknown".equalsIgnoreCase(current)) {
            return firstNonBlank(candidate);
        }
        if ("high".equalsIgnoreCase(current) || "excellent".equalsIgnoreCase(current)) {
            return current;
        }
        return firstNonBlank(candidate, current);
    }

    private String qualityFromStatus(String status) {
        String normalized = normalize(status);
        if (normalized.contains("pass") || normalized.contains("success") || normalized.contains("resolved")) {
            return "high";
        }
        if (normalized.contains("warn") || normalized.contains("medium")) {
            return "medium";
        }
        if (normalized.contains("fail") || normalized.contains("error") || normalized.contains("block")) {
            return "low";
        }
        if (normalized.contains("no_data") || normalized.contains("missing")) {
            return "missing";
        }
        return null;
    }

    private Map<String, Object> safeMap(Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private List<AgentOpsMetricResult> safeList(List<AgentOpsMetricResult> values) {
        return values == null ? List.of() : values;
    }

    private List<AgentOpsRunLineageEvent> safeListLineage(List<AgentOpsRunLineageEvent> values) {
        return values == null ? List.of() : values;
    }

    private String displayName(AgentOpsRawSignal signal, String fallback) {
        return signal == null ? fallback : firstNonBlank(signal.getDisplayName(), signal.getCode(), fallback);
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    private String signalKey(String signalType, String code) {
        return normalize(signalType) + ":" + normalize(code);
    }

    private String snakeToCamel(String value) {
        if (value == null) {
            return "";
        }
        String[] parts = value.toLowerCase(Locale.ROOT).split("[_-]+");
        if (parts.length == 0) {
            return value;
        }
        StringBuilder builder = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            if (!parts[i].isBlank()) {
                builder.append(parts[i].substring(0, 1).toUpperCase(Locale.ROOT));
                builder.append(parts[i].substring(1));
            }
        }
        return builder.toString();
    }

    private int typeRank(String type) {
        return "raw".equalsIgnoreCase(type) ? 0 : 1;
    }

    private final class MutableSignal {
        private String code;
        private String displayName;
        private String signalType;
        private Object value;
        private BigDecimal numericValue;
        private String unit;
        private String source;
        private String qualityStatus;
        private String formula;
        private final Map<String, Object> qualityThresholds = new LinkedHashMap<>();
        private final Set<String> metricCodes = new LinkedHashSet<>();
        private final Map<String, Object> provenance = new LinkedHashMap<>();

        private void addMetric(String metricCode) {
            if (metricCode != null && !metricCode.isBlank()) {
                metricCodes.add(metricCode);
            }
        }

        private void addMetrics(Collection<String> metricCodes) {
            if (metricCodes == null) {
                return;
            }
            metricCodes.forEach(this::addMetric);
        }

        private RunInspectorResponse.SignalValueDto toDto(UUID runId, UUID scorecardId, OffsetDateTime fallbackTime) {
            Map<String, Object> provenancePayload = new LinkedHashMap<>(provenance);
            provenancePayload.putIfAbsent("runId", runId == null ? null : runId.toString());
            if (scorecardId != null) {
                provenancePayload.putIfAbsent("scorecardId", scorecardId.toString());
            }
            return RunInspectorResponse.SignalValueDto.builder()
                    .code(code)
                    .displayName(firstNonBlank(displayName, code))
                    .signalType(firstNonBlank(signalType, "raw"))
                    .value(value)
                    .numericValue(numericValue)
                    .unit(unit)
                    .source(source)
                    .observedAt(fallbackTime)
                    .qualityStatus(firstNonBlank(qualityStatus))
                    .usedMetricCodes(new ArrayList<>(metricCodes))
                    .formula(formula)
                    .qualityThresholds(new LinkedHashMap<>(qualityThresholds))
                    .provenance(provenancePayload)
                    .build();
        }
    }
}
