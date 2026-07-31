package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class SourceDataCollectionService {

    private static final int RUN_LOOKBACK_DAYS = 7;
    private static final int RUN_LIMIT = 5_000;
    private static final int SAMPLE_LIMIT = 5;
    private static final BigDecimal DEFAULT_MISSING_RATE_WARNING = new BigDecimal("0.0002");
    private static final BigDecimal DEFAULT_MISSING_RATE_CRITICAL = new BigDecimal("0.0050");
    private static final long DEFAULT_FRESHNESS_WARNING_SECONDS = 300L;
    private static final long DEFAULT_FRESHNESS_CRITICAL_SECONDS = 900L;

    private final AgentOpsRawSignalRepository rawSignalRepository;
    private final AgentOpsRunReadModelRepository runReadModelRepository;
    private final AgentOpsJsonService jsonService;
    private final MetricFormulaEvaluator formulaEvaluator;
    private final ThreadLocal<JsonReadCache> jsonReadCache = new ThreadLocal<>();

    public Mono<Integer> refreshFromRunReadModel() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Instant end = now.toInstant();
        Instant start = end.minus(RUN_LOOKBACK_DAYS, ChronoUnit.DAYS);
        return rawSignalRepository.findAllByOrderByCodeAsc()
                .collectList()
                .zipWith(runReadModelRepository.findRuns(start, end, null, RUN_LIMIT).collectList())
                // The calculation recursively inspects large JSON payloads for every signal.
                // Keep that CPU-bound work off the R2DBC network event loop that delivers
                // the collected rows, otherwise unrelated database-backed HTTP requests can
                // stall while the scheduled refresh is running.
                .publishOn(Schedulers.parallel())
                .flatMap(tuple -> withJsonReadCache(() -> {
                    List<AgentOpsRawSignal> refreshed = refreshSignals(tuple.getT1(), tuple.getT2(), now);
                    if (refreshed.isEmpty()) {
                        return Mono.just(0);
                    }
                    return Flux.fromIterable(refreshed)
                            .concatMap(rawSignalRepository::save)
                            .count()
                            .map(Long::intValue);
                }));
    }

    public Mono<Map<String, BigDecimal>> collectNumericSignalValues(AgentRunReadModel run) {
        if (run == null) {
            return Mono.just(Map.of());
        }
        return rawSignalRepository.findAllByOrderByCodeAsc()
                .collectList()
                .publishOn(Schedulers.parallel())
                .map(signals -> withJsonReadCache(() -> {
                    Map<String, AgentOpsRawSignal> signalByCode = indexSignals(signals);
                    Map<AgentRunReadModel, Map<String, BigDecimal>> numericValuesByRun =
                            new IdentityHashMap<>();
                    Map<String, BigDecimal> values = new LinkedHashMap<>();
                    for (AgentOpsRawSignal signal : signals) {
                        if (signal == null || signal.getCode() == null || signal.getCode().isBlank()) {
                            continue;
                        }
                        numericValue(extractValue(
                                signal,
                                run,
                                signalByCode,
                                numericValuesByRun,
                                new LinkedHashSet<>()
                        ))
                                .ifPresent(value -> putVariable(values, signal.getCode(), value));
                    }
                    return values;
                }));
    }

    private List<AgentOpsRawSignal> refreshSignals(
            List<AgentOpsRawSignal> signals,
            List<AgentRunReadModel> runs,
            OffsetDateTime now
    ) {
        if (signals == null || signals.isEmpty() || runs == null || runs.isEmpty()) {
            return List.of();
        }
        Map<String, AgentOpsRawSignal> signalByCode = indexSignals(signals);
        Map<AgentRunReadModel, Map<String, BigDecimal>> numericValuesByRun =
                new IdentityHashMap<>();
        List<AgentOpsRawSignal> refreshed = new ArrayList<>();
        for (AgentOpsRawSignal signal : signals) {
            if (signal == null || signal.getCode() == null || signal.getCode().isBlank()) {
                continue;
            }
            SignalObservations observations = collectObservations(
                    signal,
                    runs,
                    signalByCode,
                    numericValuesByRun
            );
            if (observations.totalRuns() <= 0) {
                continue;
            }
            applyObservations(signal, observations, now);
            refreshed.add(signal);
        }
        return refreshed;
    }

    private Map<String, AgentOpsRawSignal> indexSignals(List<AgentOpsRawSignal> signals) {
        Map<String, AgentOpsRawSignal> result = new LinkedHashMap<>();
        if (signals == null) {
            return result;
        }
        for (AgentOpsRawSignal signal : signals) {
            String code = normalizeText(signal == null ? null : signal.getCode());
            if (!code.isBlank()) {
                result.put(code, signal);
            }
        }
        return result;
    }

    private SignalObservations collectObservations(
            AgentOpsRawSignal signal,
            List<AgentRunReadModel> runs,
            Map<String, AgentOpsRawSignal> signalByCode,
            Map<AgentRunReadModel, Map<String, BigDecimal>> numericValuesByRun
    ) {
        List<SignalObservation> observations = new ArrayList<>();
        for (AgentRunReadModel run : runs) {
            Object value = extractValue(
                    signal,
                    run,
                    signalByCode,
                    numericValuesByRun,
                    new LinkedHashSet<>()
            );
            if (value != null) {
                observations.add(new SignalObservation(run, value));
            }
        }
        observations.sort(Comparator.comparing(SignalObservation::timestamp, Comparator.nullsLast(Comparator.reverseOrder())));
        return new SignalObservations(runs.size(), observations);
    }

    private void applyObservations(
            AgentOpsRawSignal signal,
            SignalObservations observations,
            OffsetDateTime now
    ) {
        List<SignalObservation> values = observations.values();
        int totalRuns = observations.totalRuns();
        int observedRuns = values.size();
        OffsetDateTime lastSeenAt = values.stream()
                .map(SignalObservation::timestamp)
                .filter(Objects::nonNull)
                .max(OffsetDateTime::compareTo)
                .orElse(signal.getLastSeenAt());
        long volume24h = values.stream()
                .map(SignalObservation::timestamp)
                .filter(Objects::nonNull)
                .filter(timestamp -> !timestamp.isBefore(now.minusHours(24)))
                .count();
        long volume7d = observedRuns;
        long volume7dAvg = volume7d <= 0 ? 0 : Math.max(1, Math.round(volume7d / (double) RUN_LOOKBACK_DAYS));

        signal.setSampleValues(jsonService.toJson(values.stream()
                .limit(SAMPLE_LIMIT)
                .map(this::sampleValue)
                .toList()));
        signal.setVolume24h(volume24h);
        signal.setVolume7d(volume7d);
        signal.setVolume7dAvg(volume7dAvg);
        signal.setVolumeDeltaPercent(volumeDelta(volume24h, volume7dAvg));
        signal.setMissingRate(missingRate(totalRuns, observedRuns));
        signal.setLastSeenAt(lastSeenAt);
        signal.setFreshnessSeconds(freshnessSeconds(lastSeenAt, now));
        signal.setQualityStatus(qualityStatus(signal));
        signal.setChangedBy("source-data-collector");
        signal.setUpdatedAt(now);
    }

    private Map<String, Object> sampleValue(SignalObservation observation) {
        AgentRunReadModel run = observation.run();
        Map<String, Object> sample = new LinkedHashMap<>();
        sample.put("runId", run.id() == null ? null : run.id().toString());
        sample.put("agentName", run.agentName());
        sample.put("status", run.status());
        sample.put("verdict", run.verdict());
        sample.put("model", run.modelName());
        sample.put("timestamp", observation.timestamp());
        sample.put("value", observation.value());
        return sample;
    }

    private Object extractValue(
            AgentOpsRawSignal signal,
            AgentRunReadModel run,
            Map<String, AgentOpsRawSignal> signalByCode,
            Map<AgentRunReadModel, Map<String, BigDecimal>> numericValuesByRun,
            Set<String> resolving
    ) {
        String code = normalizeText(signal == null ? null : signal.getCode());
        if (code.isBlank()) {
            return null;
        }
        if (!resolving.add(code)) {
            return null;
        }
        Object configuredValue = configuredSignalValue(
                signal,
                run,
                signalByCode,
                numericValuesByRun,
                resolving
        );
        resolving.remove(code);
        if (configuredValue != null) {
            return configuredValue;
        }
        if ("output_payload_value".equals(normalizeText(safeMap(signal.getFormulaConfig()).get("operator")))) {
            return null;
        }
        return valueForConfiguredSource(code, run).orElse(null);
    }

    private Object configuredSignalValue(
            AgentOpsRawSignal signal,
            AgentRunReadModel run,
            Map<String, AgentOpsRawSignal> signalByCode,
            Map<AgentRunReadModel, Map<String, BigDecimal>> numericValuesByRun,
            Set<String> resolving
    ) {
        Map<String, Object> config = safeMap(signal.getFormulaConfig());
        String formula = signal.getFormula();
        if (config.isEmpty() && (formula == null || formula.isBlank())) {
            return null;
        }
        Map<String, BigDecimal> variables = new LinkedHashMap<>(
                numericValuesByRun.computeIfAbsent(run, this::numericRunValues)
        );
        for (String sourceCode : safeStringList(signal.getSourceSignalCodes())) {
            Object value = resolveSourceSignal(
                    sourceCode,
                    run,
                    signalByCode,
                    numericValuesByRun,
                    resolving
            );
            numericValue(value).ifPresent(numeric -> putVariable(variables, sourceCode, numeric));
        }
        Optional<Object> configuredOperatorValue = configuredOperatorValue(config, run, variables);
        if (configuredOperatorValue.isPresent()) {
            return configuredOperatorValue.get();
        }
        MetricFormulaEvaluator.FormulaEvaluationResult result = formulaEvaluator.evaluateConfigured(formula, config, variables);
        return result.hasValue() ? result.value() : null;
    }

    private Object resolveSourceSignal(
            String sourceCode,
            AgentRunReadModel run,
            Map<String, AgentOpsRawSignal> signalByCode,
            Map<AgentRunReadModel, Map<String, BigDecimal>> numericValuesByRun,
            Set<String> resolving
    ) {
        String normalized = normalizeText(sourceCode);
        if (normalized.isBlank()) {
            return null;
        }
        AgentOpsRawSignal sourceSignal = signalByCode == null ? null : signalByCode.get(normalized);
        if (sourceSignal != null) {
            return extractValue(
                    sourceSignal,
                    run,
                    signalByCode,
                    numericValuesByRun,
                    resolving
            );
        }
        return valueForConfiguredSource(sourceCode, run).orElse(null);
    }

    private Optional<Object> configuredOperatorValue(
            Map<String, Object> config,
            AgentRunReadModel run,
            Map<String, BigDecimal> variables
    ) {
        String operator = normalizeText(config.get("operator"));
        return switch (operator) {
            case "run_field" -> configuredRunFieldValue(config, run);
            case "sum_available" -> configuredSumAvailableValue(config, variables);
            case "payload_value", "payload_field" -> configuredPayloadValue(config, run);
            case "output_payload_value" -> configuredOutputPayloadValue(config, run);
            case "payload_count", "collection_count" -> configuredPayloadCount(config, run);
            case "payload_filtered_count", "filtered_collection_count" -> configuredPayloadFilteredCount(config, run);
            case "payload_flag", "boolean_flag" -> configuredPayloadFlag(config, run);
            case "presence" -> configuredPresenceValue(config, run);
            case "presence_pair" -> configuredPresencePairValue(config, run);
            case "status_flag" -> configuredStatusFlagValue(config, run);
            case "failure_status_flag" -> configuredFailureStatusFlagValue(run);
            case "threshold_flag", "condition_flag" -> configuredThresholdFlagValue(config, run, variables);
            case "capture", "extract", "classify", "derive" -> configuredSourceValue(config, run);
            case "bundle" -> configuredBundleValue(config, run);
            case "validate" -> configuredValidationValue(config, run);
            default -> Optional.empty();
        };
    }

    private Optional<Object> configuredRunFieldValue(Map<String, Object> config, AgentRunReadModel run) {
        String field = configText(config, "field", "input", "source", "signal");
        if (field == null || field.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(runFieldValue(run, field))
                .map(value -> coerceConfiguredValue(value, config));
    }

    private Optional<Object> configuredSumAvailableValue(Map<String, Object> config, Map<String, BigDecimal> variables) {
        List<String> inputs = configList(config.get("inputs"));
        if (inputs.isEmpty()) {
            return Optional.empty();
        }
        BigDecimal total = BigDecimal.ZERO;
        boolean hasValue = false;
        for (String input : inputs) {
            BigDecimal value = variables == null ? null : variables.get(input);
            if (value == null && variables != null) {
                value = variables.get(camelToSnake(input));
            }
            if (value != null) {
                total = total.add(value);
                hasValue = true;
            }
        }
        return hasValue ? Optional.of(total) : Optional.empty();
    }

    private Optional<Object> configuredPayloadValue(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = configuredKeys(config);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        return findFirstPayloadValue(run, keys)
                .map(value -> coerceConfiguredValue(value, config));
    }

    private Optional<Object> configuredOutputPayloadValue(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = configuredKeys(config);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> output = safeMap(run.outputResult());
        for (String key : keys) {
            Optional<Object> value = findValue(output, Set.of(normalizeKey(key)));
            if (value.isPresent()) {
                return value.map(raw -> coerceConfiguredValue(raw, config));
            }
        }
        return Optional.empty();
    }

    private Optional<Object> configuredPayloadCount(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = configuredKeys(config);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        return findFirstPayloadValue(run, keys)
                .flatMap(value -> countValue(value)
                        .map(count -> (Object) BigDecimal.valueOf(count))
                        .or(() -> numericValue(value).map(numeric -> (Object) numeric)));
    }

    private Optional<Object> configuredPayloadFilteredCount(Map<String, Object> config, AgentRunReadModel run) {
        List<String> valueKeys = configList(firstPresent(config, "valueKeys", "directKeys", "countKeys"));
        Optional<BigDecimal> directValue = valueKeys.isEmpty()
                ? Optional.empty()
                : findFirstPayloadValue(run, valueKeys)
                .flatMap(value -> countValue(value).map(BigDecimal::valueOf).or(() -> numericValue(value)));
        if (directValue.isPresent()) {
            return directValue.map(value -> (Object) value);
        }

        List<String> collectionKeys = configList(firstPresent(config, "collectionKeys", "keys", "input"));
        if (collectionKeys.isEmpty()) {
            return Optional.empty();
        }
        Optional<Object> collectionValue = findFirstPayloadValue(run, collectionKeys);
        if (collectionValue.isEmpty()) {
            return Optional.empty();
        }
        if (!(collectionValue.get() instanceof Collection<?> collection)) {
            return countValue(collectionValue.get()).map(count -> (Object) BigDecimal.valueOf(count));
        }
        List<String> matchFields = configList(firstPresent(config, "matchFields", "fields"));
        List<String> containsAny = configList(firstPresent(config, "containsAny", "contains"));
        List<String> flagKeys = configList(firstPresent(config, "flagKeys", "booleanKeys"));
        long count = collection.stream()
                .filter(item -> matchesConfiguredFilter(item, matchFields, containsAny, flagKeys))
                .count();
        return Optional.of(BigDecimal.valueOf(count));
    }

    private Optional<Object> configuredPayloadFlag(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = configuredKeys(config);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        return findFirstPayloadValue(run, keys)
                .flatMap(this::booleanValue)
                .map(value -> (Object) booleanRatio(value));
    }

    private Optional<Object> configuredPresenceValue(Map<String, Object> config, AgentRunReadModel run) {
        String input = configText(config, "input", "source", "signal");
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }
        if (configuredInputPresent(input, run)) {
            return Optional.of(BigDecimal.ONE);
        }
        return hasPayload(run) ? Optional.of(BigDecimal.ZERO) : Optional.empty();
    }

    private Optional<Object> configuredPresencePairValue(Map<String, Object> config, AgentRunReadModel run) {
        List<String> inputs = configList(config.get("inputs"));
        if (inputs.isEmpty() || !hasPayload(run)) {
            return Optional.empty();
        }
        boolean allPresent = inputs.stream().allMatch(input -> configuredInputPresent(input, run));
        return Optional.of(booleanRatio(allPresent));
    }

    private Optional<Object> configuredStatusFlagValue(Map<String, Object> config, AgentRunReadModel run) {
        String input = configText(config, "input", "source", "signal");
        String status = input == null || input.isBlank()
                ? run.status()
                : valueForConfiguredSource(input, run).map(Object::toString).orElse(null);
        // An explicitly configured field is part of the signal contract.
        // Falling back to the general run status would turn "no verdict" into
        // a successful scenario and fabricate coverage for unrelated runs.
        String normalized = normalizeText(status);
        if (Set.of("passed", "pass", "success", "succeeded", "green", "completed", "ok").contains(normalized)) {
            return Optional.of(BigDecimal.ONE);
        }
        if (Set.of("failed", "fail", "error", "red", "broken", "timeout", "blocked").contains(normalized)) {
            return Optional.of(BigDecimal.ZERO);
        }
        return Optional.empty();
    }

    private Optional<Object> configuredFailureStatusFlagValue(AgentRunReadModel run) {
        String normalized = normalizeText(run.status());
        if (Set.of("failed", "fail", "error", "red", "broken", "timeout", "blocked").contains(normalized)) {
            return Optional.of(BigDecimal.ONE);
        }
        if (Set.of("passed", "pass", "success", "succeeded", "green", "completed", "ok").contains(normalized)) {
            return Optional.of(BigDecimal.ZERO);
        }
        return Optional.empty();
    }

    private Optional<Object> configuredThresholdFlagValue(
            Map<String, Object> config,
            AgentRunReadModel run,
            Map<String, BigDecimal> variables
    ) {
        String input = configText(config, "input", "source", "signal");
        if (input == null || input.isBlank()) {
            return Optional.empty();
        }
        BigDecimal value = variables == null ? null : variables.get(input);
        if (value == null && variables != null) {
            value = variables.get(camelToSnake(input));
        }
        if (value == null) {
            value = valueForConfiguredSource(input, run)
                    .flatMap(this::numericValue)
                    .orElseGet(() -> findFirstPayloadValue(run, List.of(input)).flatMap(this::numericValue).orElse(null));
        }
        if (value == null) {
            return Optional.empty();
        }
        return Optional.of(booleanRatio(matchesCondition(value, configText(config, "condition", "operatorCondition"), numberValue(config.get("threshold")))));
    }

    private Optional<Object> configuredSourceValue(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = explicitConfiguredKeys(config);
        Optional<Object> byKey = keys.isEmpty()
                ? Optional.empty()
                : findPayloadValue(run, keys.toArray(String[]::new));
        if (byKey.isPresent()) {
            return byKey.map(value -> coerceConfiguredValue(value, config));
        }
        String source = configText(config, "source", "input", "signal");
        return valueForConfiguredSource(source, run)
                .map(value -> coerceConfiguredValue(value, config));
    }

    private Optional<Object> configuredBundleValue(Map<String, Object> config, AgentRunReadModel run) {
        List<String> inputs = configList(config.get("inputs"));
        if (inputs.isEmpty()) {
            inputs = configuredKeys(config);
        }
        if (inputs.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> bundle = new LinkedHashMap<>();
        for (String input : inputs) {
            valueForConfiguredSource(input, run)
                    .ifPresent(value -> bundle.put(input, value));
        }
        return bundle.isEmpty() ? Optional.empty() : Optional.of(bundle);
    }

    private Optional<Object> configuredValidationValue(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = explicitConfiguredKeys(config);
        Optional<Object> explicit = keys.isEmpty()
                ? Optional.empty()
                : findPayloadValue(run, keys.toArray(String[]::new));
        if (explicit.isPresent()) {
            return explicit.flatMap(this::booleanValue).map(value -> (Object) booleanRatio(value));
        }
        return Optional.empty();
    }

    private Optional<Object> valueForConfiguredSource(String source, AgentRunReadModel run) {
        String normalized = normalizeText(source);
        if (normalized.isBlank()) {
            return Optional.empty();
        }
        if (Set.of("input_payload", "inputpayload", "prompt_payload", "request_payload", "prompt", "request").contains(normalized)) {
            return nonEmpty(safeMap(run.inputPayload()));
        }
        if (Set.of("output_result", "outputresult", "output_payload", "response_payload", "response", "answer").contains(normalized)) {
            return nonEmpty(safeMap(run.outputResult()));
        }
        if (Set.of("payload", "all_payload", "input_output_payload").contains(normalized)) {
            return nonEmpty(payload(run));
        }
        if (Set.of("tool_calls", "toolcalls").contains(normalized)) {
            return findPayloadValue(run, "toolCalls", "tool_calls", "toolExecutions", "tool_executions");
        }
        if (Set.of("tool_results", "toolresults").contains(normalized)) {
            return findPayloadValue(run, "toolResults", "tool_results", "toolOutputs", "tool_outputs");
        }
        if (Set.of("response_length", "answer_length", "output_length").contains(normalized)) {
            return outputText(run).map(text -> (Object) BigDecimal.valueOf(text.length()));
        }
        Object directRunField = runFieldValue(run, source);
        if (directRunField != null) {
            return Optional.of(directRunField);
        }
        return findPayloadValue(run, source, camelToSnake(source));
    }

    private Optional<Object> nonEmpty(Map<String, Object> value) {
        return value == null || value.isEmpty() ? Optional.empty() : Optional.of(value);
    }

    private Optional<String> outputText(AgentRunReadModel run) {
        return findPayloadValue(run, "response", "answer", "content", "text", "message")
                .map(Object::toString)
                .filter(text -> !text.isBlank());
    }

    private boolean configuredInputPresent(String input, AgentRunReadModel run) {
        String normalized = normalizeText(input);
        if (Set.of("input_payload", "inputpayload", "prompt_payload", "prompt").contains(normalized)) {
            return hasInputPayload(run);
        }
        if (Set.of("output_result", "outputresult", "output_payload", "response").contains(normalized)) {
            return hasOutputPayload(run);
        }
        return findPayloadValue(run, input).isPresent();
    }

    private List<String> configuredKeys(Map<String, Object> config) {
        List<String> keys = new ArrayList<>(configList(config.get("keys")));
        if (!keys.isEmpty()) {
            return keys;
        }
        String singleKey = configText(config, "key", "input", "source", "signal");
        return singleKey == null || singleKey.isBlank() ? List.of() : List.of(singleKey);
    }

    private List<String> explicitConfiguredKeys(Map<String, Object> config) {
        List<String> keys = new ArrayList<>(configList(config.get("keys")));
        String singleKey = configText(config, "key");
        if (singleKey != null && !singleKey.isBlank()) {
            keys.add(singleKey);
        }
        return keys;
    }

    private Object firstPresent(Map<String, Object> config, String... keys) {
        if (config == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            Object value = config.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Object coerceConfiguredValue(Object value, Map<String, Object> config) {
        String valueType = normalizeText(configText(config, "valueType", "dataType", "type"));
        if (Set.of("boolean", "bool", "flag").contains(valueType)) {
            return booleanValue(value).map(this::booleanRatio).orElse(null);
        }
        if (Set.of("number", "numeric", "decimal", "integer", "count", "ratio", "percent").contains(valueType)) {
            return numericValue(value).orElse(null);
        }
        if (Set.of("string", "text", "enum", "decision").contains(valueType)) {
            return value == null ? null : value.toString();
        }
        return value;
    }

    private Object runFieldValue(AgentRunReadModel run, String field) {
        String normalized = normalizeKey(field);
        return switch (normalized) {
            case "id", "runid" -> run.id();
            case "agentname" -> run.agentName();
            case "agentlevel" -> run.agentLevel();
            case "status" -> run.status();
            case "durationms", "latencyms", "responsetime" -> run.durationMs();
            case "startedat", "timestamp" -> run.startedAt();
            case "modelname", "model" -> run.modelName();
            case "costusd", "totalcostusd", "costperrun" -> run.costUsd();
            case "totaltokens" -> run.totalTokens();
            case "inputtokens", "prompttokens" -> run.inputTokens();
            case "outputtokens", "completiontokens" -> run.outputTokens();
            case "retrycount" -> run.retryCount();
            case "verdict" -> run.verdict();
            case "baselinecostdeltapercent" -> run.baselineCostDeltaPercent();
            default -> null;
        };
    }

    private String configText(Map<String, Object> config, String... keys) {
        for (String key : keys) {
            Object value = config.get(key);
            if (value != null && !value.toString().isBlank()) {
                return value.toString();
            }
        }
        return null;
    }

    private List<String> configList(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }

    private Map<String, BigDecimal> numericRunValues(AgentRunReadModel run) {
        Map<String, BigDecimal> values = new LinkedHashMap<>();
        putVariable(values, "prompt_tokens", number(run.inputTokens()));
        putVariable(values, "completion_tokens", number(run.outputTokens()));
        putVariable(values, "total_tokens", totalTokens(run));
        putVariable(values, "total_cost_usd", number(run.costUsd()));
        putVariable(values, "latency_ms", number(run.durationMs()));
        if (run.durationMs() != null) {
            putVariable(values, "latency_sec", BigDecimal.valueOf(run.durationMs()).divide(BigDecimal.valueOf(1000), 6, RoundingMode.HALF_UP));
        }
        putVariable(values, "retry_count", number(run.retryCount()));
        putVariable(values, "retry_rate", run.retryCount() == null ? null : booleanRatio(run.retryCount() > 0));
        putVariable(values, "baseline_cost_delta_percent", number(run.baselineCostDeltaPercent()));
        flattenNumericValues(values, safeMap(run.inputPayload()));
        flattenNumericValues(values, safeMap(run.outputResult()));
        return values;
    }

    private void flattenNumericValues(Map<String, BigDecimal> values, Object node) {
        if (node instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                if (key != null) {
                    numericValue(value).ifPresent(numeric -> putVariable(values, key.toString(), numeric));
                }
                flattenNumericValues(values, value);
            });
        } else if (node instanceof Collection<?> collection) {
            collection.forEach(value -> flattenNumericValues(values, value));
        }
    }

    private void putVariable(Map<String, BigDecimal> values, String key, BigDecimal value) {
        if (values == null || key == null || key.isBlank() || value == null) {
            return;
        }
        values.put(key, value);
        values.put(camelToSnake(key), value);
    }

    private BigDecimal totalTokens(AgentRunReadModel run) {
        if (run.totalTokens() != null) {
            return number(run.totalTokens());
        }
        if (run.inputTokens() == null && run.outputTokens() == null) {
            return null;
        }
        return BigDecimal.valueOf(defaultInt(run.inputTokens()) + defaultInt(run.outputTokens()));
    }

    private Optional<Integer> collectionCount(AgentRunReadModel run, String... keys) {
        return findPayloadValue(run, keys)
                .flatMap(this::countValue);
    }

    private Optional<Integer> countValue(Object value) {
        if (value instanceof Collection<?> collection) {
            return Optional.of(collection.size());
        }
        if (value instanceof Map<?, ?> map) {
            return Optional.of(map.size());
        }
        return Optional.empty();
    }

    private Optional<Object> findPayloadValue(AgentRunReadModel run, String... keys) {
        Set<String> normalizedKeys = new LinkedHashSet<>();
        for (String key : keys) {
            normalizedKeys.add(normalizeKey(key));
        }
        return findValue(payload(run), normalizedKeys);
    }

    private Optional<Object> findFirstPayloadValue(AgentRunReadModel run, List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return Optional.empty();
        }
        for (String key : keys) {
            Optional<Object> value = findPayloadValue(run, key);
            if (value.isPresent()) {
                return value;
            }
        }
        return Optional.empty();
    }

    private Map<String, Object> payload(AgentRunReadModel run) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.putAll(safeMap(run.inputPayload()));
        payload.putAll(safeMap(run.outputResult()));
        return payload;
    }

    private boolean hasPayload(AgentRunReadModel run) {
        return hasInputPayload(run) || hasOutputPayload(run);
    }

    private boolean hasInputPayload(AgentRunReadModel run) {
        return !safeMap(run.inputPayload()).isEmpty();
    }

    private boolean hasOutputPayload(AgentRunReadModel run) {
        return !safeMap(run.outputResult()).isEmpty();
    }

    private Map<String, Object> safeMap(Json json) {
        if (json == null) {
            return Map.of();
        }
        try {
            JsonReadCache cache = jsonReadCache.get();
            return cache == null
                    ? jsonService.toMap(json)
                    : cache.maps().computeIfAbsent(json, jsonService::toMap);
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private List<String> safeStringList(Json json) {
        if (json == null) {
            return List.of();
        }
        try {
            JsonReadCache cache = jsonReadCache.get();
            return cache == null
                    ? jsonService.toStringList(json)
                    : cache.stringLists().computeIfAbsent(
                            json,
                            jsonService::toStringList
                    );
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private <T> T withJsonReadCache(Supplier<T> work) {
        if (jsonReadCache.get() != null) {
            return work.get();
        }
        jsonReadCache.set(new JsonReadCache(
                new IdentityHashMap<>(),
                new IdentityHashMap<>()
        ));
        try {
            return work.get();
        } finally {
            jsonReadCache.remove();
        }
    }

    private Optional<Object> findValue(Object node, Set<String> normalizedKeys) {
        if (node instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null && normalizedKeys.contains(normalizeKey(entry.getKey().toString()))) {
                    return Optional.ofNullable(entry.getValue());
                }
            }
            for (Object value : map.values()) {
                Optional<Object> nested = findValue(value, normalizedKeys);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        } else if (node instanceof Collection<?> collection) {
            for (Object item : collection) {
                Optional<Object> nested = findValue(item, normalizedKeys);
                if (nested.isPresent()) {
                    return nested;
                }
            }
        }
        return Optional.empty();
    }

    private boolean matchesConfiguredFilter(
            Object item,
            List<String> matchFields,
            List<String> containsAny,
            List<String> flagKeys
    ) {
        if (!(item instanceof Map<?, ?> map)) {
            return false;
        }
        for (String flagKey : flagKeys) {
            Optional<Boolean> flag = booleanValue(objectValue(map, flagKey));
            if (flag.orElse(false)) {
                return true;
            }
        }
        if (matchFields.isEmpty() || containsAny.isEmpty()) {
            return false;
        }
        List<String> normalizedMarkers = containsAny.stream()
                .map(this::normalizeText)
                .filter(marker -> !marker.isBlank())
                .toList();
        for (String field : matchFields) {
            String text = normalizeText(objectValue(map, field));
            if (!text.isBlank() && normalizedMarkers.stream().anyMatch(text::contains)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesCondition(BigDecimal value, String condition, BigDecimal configuredThreshold) {
        String normalized = normalizeText(condition);
        BigDecimal threshold = configuredThreshold == null ? BigDecimal.ZERO : configuredThreshold;
        if (normalized.isBlank() || normalized.equals(">0") || normalized.equals("gt0")) {
            return value.compareTo(threshold) > 0;
        }
        return switch (normalized) {
            case ">=0", "gte0" -> value.compareTo(threshold) >= 0;
            case "<0", "lt0" -> value.compareTo(threshold) < 0;
            case "<=0", "lte0" -> value.compareTo(threshold) <= 0;
            case "==0", "=0", "eq0" -> value.compareTo(threshold) == 0;
            default -> {
                if (normalized.startsWith(">=")) {
                    yield value.compareTo(numberValue(normalized.substring(2), threshold)) >= 0;
                }
                if (normalized.startsWith(">")) {
                    yield value.compareTo(numberValue(normalized.substring(1), threshold)) > 0;
                }
                if (normalized.startsWith("<=")) {
                    yield value.compareTo(numberValue(normalized.substring(2), threshold)) <= 0;
                }
                if (normalized.startsWith("<")) {
                    yield value.compareTo(numberValue(normalized.substring(1), threshold)) < 0;
                }
                if (normalized.startsWith("==") || normalized.startsWith("=")) {
                    String raw = normalized.startsWith("==") ? normalized.substring(2) : normalized.substring(1);
                    yield value.compareTo(numberValue(raw, threshold)) == 0;
                }
                yield value.compareTo(threshold) > 0;
            }
        };
    }

    private BigDecimal numberValue(Object value, BigDecimal fallback) {
        return numericValue(value).orElse(fallback);
    }

    private BigDecimal numberValue(Object value) {
        return numericValue(value).orElse(null);
    }

    private Optional<BigDecimal> numericValue(Object value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof BigDecimal decimal) {
            return Optional.of(decimal);
        }
        if (value instanceof Number number) {
            return Optional.of(BigDecimal.valueOf(number.doubleValue()));
        }
        if (value instanceof Boolean bool) {
            return Optional.of(booleanRatio(bool));
        }
        try {
            return Optional.of(new BigDecimal(value.toString()));
        } catch (RuntimeException ignored) {
            return Optional.empty();
        }
    }

    private Optional<Boolean> booleanValue(Object value) {
        if (value == null) {
            return Optional.empty();
        }
        if (value instanceof Boolean bool) {
            return Optional.of(bool);
        }
        if (value instanceof Number number) {
            return Optional.of(number.doubleValue() != 0D);
        }
        String normalized = normalizeText(value.toString());
        if (Set.of("true", "yes", "y", "1", "pass", "passed", "success", "accepted").contains(normalized)) {
            return Optional.of(true);
        }
        if (Set.of("false", "no", "n", "0", "fail", "failed", "rejected").contains(normalized)) {
            return Optional.of(false);
        }
        return Optional.empty();
    }

    private BigDecimal number(Number value) {
        return value == null ? null : BigDecimal.valueOf(value.doubleValue());
    }

    private BigDecimal booleanRatio(boolean value) {
        return value ? BigDecimal.ONE : BigDecimal.ZERO;
    }

    private BigDecimal missingRate(int totalRuns, int observedRuns) {
        if (totalRuns <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(Math.max(totalRuns - observedRuns, 0))
                .divide(BigDecimal.valueOf(totalRuns), 6, RoundingMode.HALF_UP);
    }

    private BigDecimal volumeDelta(long volume24h, long volume7dAvg) {
        if (volume7dAvg <= 0) {
            return BigDecimal.ZERO;
        }
        return BigDecimal.valueOf(volume24h - volume7dAvg)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(volume7dAvg), 4, RoundingMode.HALF_UP);
    }

    private Long freshnessSeconds(OffsetDateTime lastSeenAt, OffsetDateTime now) {
        if (lastSeenAt == null) {
            return null;
        }
        return Math.max(0, Duration.between(lastSeenAt, now).toSeconds());
    }

    private String qualityStatus(AgentOpsRawSignal signal) {
        BigDecimal missingRate = defaultDecimal(signal.getMissingRate());
        Long freshness = signal.getFreshnessSeconds();
        if (missingRate.compareTo(threshold(signal, "missingRateCritical", DEFAULT_MISSING_RATE_CRITICAL)) >= 0
                || freshness != null && freshness >= thresholdLong(signal, "freshnessCriticalSeconds", DEFAULT_FRESHNESS_CRITICAL_SECONDS)) {
            return "critical";
        }
        if (missingRate.compareTo(threshold(signal, "missingRateWarning", DEFAULT_MISSING_RATE_WARNING)) >= 0
                || freshness != null && freshness >= thresholdLong(signal, "freshnessWarningSeconds", DEFAULT_FRESHNESS_WARNING_SECONDS)) {
            return "attention";
        }
        if (missingRate.compareTo(BigDecimal.ZERO) == 0 && freshness != null && freshness < 60) {
            return "excellent";
        }
        return "good";
    }

    private BigDecimal threshold(AgentOpsRawSignal signal, String key, BigDecimal fallback) {
        Object value = safeMap(signal.getQualityThresholds()).get(key);
        return numericValue(value).orElse(fallback);
    }

    private long thresholdLong(AgentOpsRawSignal signal, String key, long fallback) {
        Object value = safeMap(signal.getQualityThresholds()).get(key);
        return numericValue(value).map(BigDecimal::longValue).orElse(fallback);
    }

    private BigDecimal defaultDecimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private int defaultInt(Integer value) {
        return value == null ? 0 : value;
    }

    private String normalizeText(Object value) {
        return value == null ? "" : value.toString().trim().toLowerCase(Locale.ROOT);
    }

    private String camelToSnake(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return value.replaceAll("([a-z])([A-Z])", "$1_$2")
                .replace('-', '_')
                .toLowerCase(Locale.ROOT);
    }

    private String normalizeKey(String value) {
        String normalized = normalizeText(value);
        StringBuilder result = new StringBuilder(normalized.length());
        for (int index = 0; index < normalized.length(); index++) {
            char character = normalized.charAt(index);
            if (character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9') {
                result.append(character);
            }
        }
        return result.toString();
    }

    private Object objectValue(Map<?, ?> map, String key) {
        return map.entrySet().stream()
                .filter(entry -> key.equalsIgnoreCase(entry.getKey() == null ? "" : entry.getKey().toString()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private record JsonReadCache(
            Map<Json, Map<String, Object>> maps,
            Map<Json, List<String>> stringLists
    ) {
    }

    private record SignalObservations(int totalRuns, List<SignalObservation> values) {
    }

    private record SignalObservation(AgentRunReadModel run, Object value) {

        OffsetDateTime timestamp() {
            return run.startedAt();
        }
    }
}
