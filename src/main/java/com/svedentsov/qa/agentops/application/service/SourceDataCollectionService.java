package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import com.svedentsov.qa.agentops.domain.metrics.repository.AgentOpsRunReadModelRepository;
import com.svedentsov.qa.agentops.domain.rawsignal.entity.AgentOpsRawSignal;
import com.svedentsov.qa.agentops.domain.rawsignal.repository.AgentOpsRawSignalRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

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

    public Mono<Integer> refreshFromRunReadModel() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        Instant end = now.toInstant();
        Instant start = end.minus(RUN_LOOKBACK_DAYS, ChronoUnit.DAYS);
        return rawSignalRepository.findAllByOrderByCodeAsc()
                .collectList()
                .zipWith(runReadModelRepository.findRuns(start, end, null, RUN_LIMIT).collectList())
                .flatMap(tuple -> {
                    List<AgentOpsRawSignal> refreshed = refreshSignals(tuple.getT1(), tuple.getT2(), now);
                    if (refreshed.isEmpty()) {
                        return Mono.just(0);
                    }
                    return Flux.fromIterable(refreshed)
                            .concatMap(rawSignalRepository::save)
                            .count()
                            .map(Long::intValue);
                });
    }

    public Mono<Map<String, BigDecimal>> collectNumericSignalValues(AgentRunReadModel run) {
        if (run == null) {
            return Mono.just(Map.of());
        }
        return rawSignalRepository.findAllByOrderByCodeAsc()
                .collectList()
                .map(signals -> {
                    Map<String, BigDecimal> values = new LinkedHashMap<>();
                    for (AgentOpsRawSignal signal : signals) {
                        if (signal == null || signal.getCode() == null || signal.getCode().isBlank()) {
                            continue;
                        }
                        numericValue(extractValue(signal, run))
                                .ifPresent(value -> putVariable(values, signal.getCode(), value));
                    }
                    return values;
                });
    }

    private List<AgentOpsRawSignal> refreshSignals(
            List<AgentOpsRawSignal> signals,
            List<AgentRunReadModel> runs,
            OffsetDateTime now
    ) {
        if (signals == null || signals.isEmpty() || runs == null || runs.isEmpty()) {
            return List.of();
        }
        List<AgentOpsRawSignal> refreshed = new ArrayList<>();
        for (AgentOpsRawSignal signal : signals) {
            if (signal == null || signal.getCode() == null || signal.getCode().isBlank()) {
                continue;
            }
            SignalObservations observations = collectObservations(signal, runs);
            if (observations.totalRuns() <= 0) {
                continue;
            }
            applyObservations(signal, observations, now);
            refreshed.add(signal);
        }
        return refreshed;
    }

    private SignalObservations collectObservations(AgentOpsRawSignal signal, List<AgentRunReadModel> runs) {
        List<SignalObservation> observations = new ArrayList<>();
        for (AgentRunReadModel run : runs) {
            Object value = extractValue(signal, run);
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

    private Object extractValue(AgentOpsRawSignal signal, AgentRunReadModel run) {
        String code = normalizeText(signal == null ? null : signal.getCode());
        if (code.isBlank()) {
            return null;
        }
        Object configuredValue = configuredSignalValue(signal, run);
        if (configuredValue != null) {
            return configuredValue;
        }
        return valueByCode(code, run);
    }

    private Object valueByCode(String signalCode, AgentRunReadModel run) {
        String code = normalizeText(signalCode);
        return switch (code) {
            case "prompt_tokens" -> number(run.inputTokens());
            case "completion_tokens" -> number(run.outputTokens());
            case "total_tokens" -> totalTokens(run);
            case "total_cost_usd" -> number(run.costUsd());
            case "cost_per_1k_tokens" -> costPerThousandTokens(run);
            case "latency_ms" -> number(run.durationMs());
            case "latency_sec" -> run.durationMs() == null
                    ? null
                    : BigDecimal.valueOf(run.durationMs()).divide(BigDecimal.valueOf(1000), 4, RoundingMode.HALF_UP);
            case "retry_count" -> number(run.retryCount());
            case "retry_rate" -> run.retryCount() == null ? null : booleanRatio(run.retryCount() > 0);
            case "tool_call_count" -> toolCallCount(run);
            case "tool_error_count" -> toolErrorCount(run);
            case "timeout_count" -> timeoutCount(run);
            case "timeout_rate" -> numericValue(timeoutCount(run)).map(value -> booleanRatio(value.compareTo(BigDecimal.ZERO) > 0)).orElse(null);
            case "scenario_pass_flag" -> scenarioPassed(run).map(this::booleanRatio).orElse(null);
            case "scenario_pass_rate" -> scenarioPassed(run).map(this::booleanRatio).orElse(null);
            case "assertion_fail_count" -> numericPayloadValue(run, "assertionFailCount", "assertion_fail_count", "failedAssertions", "failed_assertions");
            case "reviewer_decision" -> stringPayloadValue(run, "reviewerDecision", "reviewer_decision", "reviewDecision", "humanReviewDecision");
            case "requirement_link_count" -> requirementLinkCount(run);
            case "policy_violation_flag" -> booleanPayloadRatio(run, "policyViolation", "policy_violation", "policyViolationFlag", "policy_violation_flag");
            case "hallucination_flag" -> booleanPayloadRatio(run, "hallucination", "hallucinationFlag", "hallucination_flag");
            case "pii_exposure_flag" -> booleanPayloadRatio(run, "piiExposure", "pii_exposure", "piiExposureFlag", "pii_exposure_flag");
            case "unsupported_claim_count" -> unsupportedClaimCount(run);
            case "unsupported_claim_rate" -> unsupportedClaimRate(run);
            case "citation_count" -> collectionCount(run, "citations", "citationIds", "citation_ids")
                    .map(BigDecimal::valueOf)
                    .orElseGet(() -> numericPayloadValue(run, "citationCount", "citation_count"));
            case "baseline_diff_score" -> numericPayloadValue(run, "baselineDiffScore", "baseline_diff_score", "baselineScoreDelta");
            case "rerun_variance" -> numericPayloadValue(run, "rerunVariance", "rerun_variance", "varianceAcrossReruns");
            case "retrieval_precision_at_5" -> numericPayloadValue(run, "retrievalPrecisionAt5", "retrieval_precision_at_5", "precisionAt5");
            case "prompt_log_count" -> hasPayload(run) ? BigDecimal.ONE : null;
            case "prompt_response_pair_count" -> hasInputPayload(run) && hasOutputPayload(run) ? BigDecimal.ONE : null;
            case "prompt_version_present" -> stringPayloadValue(run, "promptVersion", "prompt_version", "promptTemplateVersion", "prompt_template_version") == null
                    ? (hasPayload(run) ? BigDecimal.ZERO : null)
                    : BigDecimal.ONE;
            case "cicd_total_tests" -> numericPayloadValue(run, "totalTests", "total_tests", "cicdTotalTests", "cicd_total_tests");
            case "cicd_passed_tests" -> numericPayloadValue(run, "passedTests", "passed_tests", "cicdPassedTests", "cicd_passed_tests");
            case "cicd_failed_tests" -> numericPayloadValue(run, "failedTests", "failed_tests", "cicdFailedTests", "cicd_failed_tests");
            case "cicd_success_flag" -> cicdSuccess(run).map(this::booleanRatio).orElse(null);
            case "cicd_duration_ms" -> numericPayloadValue(run, "cicdDurationMs", "cicd_duration_ms", "pipelineDurationMs", "pipeline_duration_ms");
            default -> findPayloadValue(run, code).orElse(null);
        };
    }

    private Object configuredSignalValue(AgentOpsRawSignal signal, AgentRunReadModel run) {
        Map<String, Object> config = safeMap(signal.getFormulaConfig());
        String formula = signal.getFormula();
        if (config.isEmpty() && (formula == null || formula.isBlank())) {
            return null;
        }
        Optional<Object> configuredOperatorValue = configuredOperatorValue(config, run);
        if (configuredOperatorValue.isPresent()) {
            return configuredOperatorValue.get();
        }
        Map<String, BigDecimal> variables = numericRunValues(run);
        for (String sourceCode : jsonService.toStringList(signal.getSourceSignalCodes())) {
            Object value = valueByCode(sourceCode, run);
            numericValue(value).ifPresent(numeric -> putVariable(variables, sourceCode, numeric));
        }
        MetricFormulaEvaluator.FormulaEvaluationResult result = formulaEvaluator.evaluateConfigured(formula, config, variables);
        return result.hasValue() ? result.value() : null;
    }

    private Optional<Object> configuredOperatorValue(Map<String, Object> config, AgentRunReadModel run) {
        String operator = normalizeText(config.get("operator"));
        return switch (operator) {
            case "run_field" -> configuredRunFieldValue(config, run);
            case "payload_value", "payload_field" -> configuredPayloadValue(config, run);
            case "payload_count", "collection_count" -> configuredPayloadCount(config, run);
            case "payload_flag", "boolean_flag" -> configuredPayloadFlag(config, run);
            case "presence" -> configuredPresenceValue(config, run);
            case "presence_pair" -> configuredPresencePairValue(config, run);
            case "status_flag" -> configuredStatusFlagValue(config, run);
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

    private Optional<Object> configuredPayloadValue(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = configuredKeys(config);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        return findPayloadValue(run, keys.toArray(String[]::new))
                .map(value -> coerceConfiguredValue(value, config));
    }

    private Optional<Object> configuredPayloadCount(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = configuredKeys(config);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        return findPayloadValue(run, keys.toArray(String[]::new))
                .flatMap(value -> countValue(value)
                        .map(count -> (Object) BigDecimal.valueOf(count))
                        .or(() -> numericValue(value).map(numeric -> (Object) numeric)));
    }

    private Optional<Object> configuredPayloadFlag(Map<String, Object> config, AgentRunReadModel run) {
        List<String> keys = configuredKeys(config);
        if (keys.isEmpty()) {
            return Optional.empty();
        }
        return findPayloadValue(run, keys.toArray(String[]::new))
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
                : stringPayloadValue(run, input);
        if (status == null || status.isBlank()) {
            status = run.status();
        }
        String normalized = normalizeText(status);
        if (Set.of("passed", "pass", "success", "succeeded", "green", "completed").contains(normalized)) {
            return Optional.of(BigDecimal.ONE);
        }
        if (Set.of("failed", "fail", "error", "red", "broken", "timeout").contains(normalized)) {
            return Optional.of(BigDecimal.ZERO);
        }
        return Optional.empty();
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
        putVariable(values, "cost_per_1k_tokens", costPerThousandTokens(run));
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

    private BigDecimal costPerThousandTokens(AgentRunReadModel run) {
        BigDecimal cost = number(run.costUsd());
        BigDecimal tokens = totalTokens(run);
        if (cost == null || tokens == null || tokens.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        return cost.multiply(BigDecimal.valueOf(1000)).divide(tokens, 6, RoundingMode.HALF_UP);
    }

    private BigDecimal toolCallCount(AgentRunReadModel run) {
        BigDecimal direct = numericPayloadValue(run, "toolCallCount", "tool_call_count", "toolCallsCount", "tool_calls_count");
        if (direct != null) {
            return direct;
        }
        return collectionCount(run, "toolCalls", "tool_calls", "toolExecutions", "tool_executions")
                .map(BigDecimal::valueOf)
                .orElse(null);
    }

    private BigDecimal toolErrorCount(AgentRunReadModel run) {
        BigDecimal direct = numericPayloadValue(run, "toolErrorCount", "tool_error_count", "toolErrors", "tool_errors");
        if (direct != null) {
            return direct;
        }
        return toolEntries(run)
                .map(entries -> BigDecimal.valueOf(entries.stream().filter(this::isFailedToolEntry).count()))
                .orElse(null);
    }

    private BigDecimal timeoutCount(AgentRunReadModel run) {
        BigDecimal direct = numericPayloadValue(run, "timeoutCount", "timeout_count", "timeouts");
        if (direct != null) {
            return direct;
        }
        Optional<List<Object>> toolEntries = toolEntries(run);
        if (toolEntries.isPresent()) {
            return BigDecimal.valueOf(toolEntries.get().stream().filter(this::isTimeoutToolEntry).count());
        }
        String status = normalizeText(run.status());
        return status.contains("timeout") ? BigDecimal.ONE : null;
    }

    private BigDecimal requirementLinkCount(AgentRunReadModel run) {
        BigDecimal direct = numericPayloadValue(run, "requirementLinkCount", "requirement_link_count", "evidenceLinkCount", "evidence_link_count");
        if (direct != null) {
            return direct;
        }
        return collectionCount(run, "requirements", "requirementIds", "requirement_ids", "evidenceLinks", "evidence_links")
                .map(BigDecimal::valueOf)
                .orElse(null);
    }

    private BigDecimal unsupportedClaimCount(AgentRunReadModel run) {
        BigDecimal direct = numericPayloadValue(run, "unsupportedClaimCount", "unsupported_claim_count", "ungroundedClaimCount", "ungrounded_claim_count");
        if (direct != null) {
            return direct;
        }
        return collectionCount(run, "unsupportedClaims", "unsupported_claims", "ungroundedClaims", "ungrounded_claims")
                .map(BigDecimal::valueOf)
                .orElse(null);
    }

    private BigDecimal unsupportedClaimRate(AgentRunReadModel run) {
        BigDecimal unsupported = unsupportedClaimCount(run);
        if (unsupported == null) {
            return null;
        }
        BigDecimal claims = numericPayloadValue(run, "claimCount", "claim_count", "claimsCount", "claims_count");
        if (claims == null) {
            claims = collectionCount(run, "claims").map(BigDecimal::valueOf).orElse(null);
        }
        if (claims == null || claims.compareTo(BigDecimal.ZERO) <= 0) {
            return booleanRatio(unsupported.compareTo(BigDecimal.ZERO) > 0);
        }
        return unsupported.divide(claims, 6, RoundingMode.HALF_UP);
    }

    private Optional<Boolean> scenarioPassed(AgentRunReadModel run) {
        Optional<Boolean> explicit = booleanPayloadValue(run, "scenarioPassFlag", "scenario_pass_flag", "scenarioPassed", "passed");
        if (explicit.isPresent()) {
            return explicit;
        }
        String verdict = normalizeText(run.verdict());
        if (Set.of("pass", "passed", "success", "succeeded", "ok").contains(verdict)) {
            return Optional.of(true);
        }
        if (Set.of("fail", "failed", "error", "blocked").contains(verdict)) {
            return Optional.of(false);
        }
        String status = normalizeText(run.status());
        if (Set.of("success", "succeeded", "passed", "completed").contains(status)) {
            return Optional.of(true);
        }
        if (Set.of("failed", "fail", "error").contains(status)) {
            return Optional.of(false);
        }
        return Optional.empty();
    }

    private Optional<Boolean> cicdSuccess(AgentRunReadModel run) {
        Optional<Boolean> explicit = booleanPayloadValue(run, "cicdSuccess", "cicd_success", "pipelinePassed", "pipeline_passed");
        if (explicit.isPresent()) {
            return explicit;
        }
        String status = stringPayloadValue(run, "cicdStatus", "cicd_status", "pipelineStatus", "pipeline_status", "testStatus", "test_status");
        if (status == null || status.isBlank()) {
            return Optional.empty();
        }
        String normalized = normalizeText(status);
        if (Set.of("passed", "pass", "success", "succeeded", "green").contains(normalized)) {
            return Optional.of(true);
        }
        if (Set.of("failed", "fail", "error", "red", "broken").contains(normalized)) {
            return Optional.of(false);
        }
        return Optional.empty();
    }

    private BigDecimal booleanPayloadRatio(AgentRunReadModel run, String... keys) {
        return booleanPayloadValue(run, keys).map(this::booleanRatio).orElse(null);
    }

    private BigDecimal numericPayloadValue(AgentRunReadModel run, String... keys) {
        return findPayloadValue(run, keys).flatMap(this::numericValue).orElse(null);
    }

    private String stringPayloadValue(AgentRunReadModel run, String... keys) {
        return findPayloadValue(run, keys)
                .map(Object::toString)
                .filter(value -> !value.isBlank())
                .orElse(null);
    }

    private Optional<Boolean> booleanPayloadValue(AgentRunReadModel run, String... keys) {
        return findPayloadValue(run, keys).flatMap(this::booleanValue);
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

    private Optional<List<Object>> toolEntries(AgentRunReadModel run) {
        return findPayloadValue(run, "toolCalls", "tool_calls", "toolExecutions", "tool_executions")
                .flatMap(value -> {
                    if (value instanceof Collection<?> collection) {
                        return Optional.of(new ArrayList<>(collection.stream().map(item -> (Object) item).toList()));
                    }
                    return Optional.empty();
                });
    }

    private boolean isFailedToolEntry(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return false;
        }
        String status = normalizeText(objectValue(map, "status"));
        String error = normalizeText(objectValue(map, "error"));
        return status.contains("fail") || status.contains("error") || !error.isBlank();
    }

    private boolean isTimeoutToolEntry(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return false;
        }
        String status = normalizeText(objectValue(map, "status"));
        String error = normalizeText(objectValue(map, "error"));
        Optional<Boolean> timeout = booleanValue(objectValue(map, "timeout"));
        return status.contains("timeout") || error.contains("timeout") || timeout.orElse(false);
    }

    private Optional<Object> findPayloadValue(AgentRunReadModel run, String... keys) {
        Set<String> normalizedKeys = new LinkedHashSet<>();
        for (String key : keys) {
            normalizedKeys.add(normalizeKey(key));
        }
        return findValue(payload(run), normalizedKeys);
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

    private Map<String, Object> safeMap(io.r2dbc.postgresql.codec.Json json) {
        try {
            return jsonService.toMap(json);
        } catch (RuntimeException ignored) {
            return Map.of();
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
        return normalizeText(value).replaceAll("[^a-z0-9]", "");
    }

    private Object objectValue(Map<?, ?> map, String key) {
        return map.entrySet().stream()
                .filter(entry -> key.equalsIgnoreCase(entry.getKey() == null ? "" : entry.getKey().toString()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private record SignalObservations(int totalRuns, List<SignalObservation> values) {
    }

    private record SignalObservation(AgentRunReadModel run, Object value) {

        OffsetDateTime timestamp() {
            return run.startedAt();
        }
    }
}
