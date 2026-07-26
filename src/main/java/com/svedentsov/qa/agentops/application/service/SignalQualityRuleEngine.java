package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.domain.signalquality.entity.AgentOpsSignalQualityRule;
import lombok.Builder;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class SignalQualityRuleEngine {

    private final AgentOpsJsonService jsonService;

    public SignalQualityRuleEngine(AgentOpsJsonService jsonService) {
        this.jsonService = jsonService;
    }

    public List<ViolationDraft> evaluate(
            List<AgentOpsSignalQualityRule> rules,
            List<RunInspectorResponse.SignalValueDto> signals,
            Map<String, Object> context
    ) {
        Map<String, RunInspectorResponse.SignalValueDto> signalMap = (signals == null ? List.<RunInspectorResponse.SignalValueDto>of() : signals).stream()
                .filter(signal -> signal.code() != null && !signal.code().isBlank())
                .collect(Collectors.toMap(
                        signal -> normalize(signal.code()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
        return (rules == null ? List.<AgentOpsSignalQualityRule>of() : rules).stream()
                .filter(AgentOpsSignalQualityRule::isEnabled)
                .map(rule -> evaluateRule(rule, signalMap, context == null ? Map.of() : context))
                .flatMap(Optional::stream)
                .toList();
    }

    private Optional<ViolationDraft> evaluateRule(
            AgentOpsSignalQualityRule rule,
            Map<String, RunInspectorResponse.SignalValueDto> signals,
            Map<String, Object> context
    ) {
        String conditionType = normalize(rule.getConditionType());
        Map<String, Object> config = safeConfig(rule);
        RunInspectorResponse.SignalValueDto signal = signals.get(normalize(rule.getSignalCode()));
        return switch (conditionType) {
            case "must_be_present" -> evaluateMustBePresent(rule, signal);
            case "gte" -> evaluateGte(rule, signal, config);
            case "lte_signal" -> evaluateLteSignal(rule, signal, signals, config);
            case "matches_model_pricing" -> evaluateModelPricing(rule, signal, signals, config);
            case "conditional_present" -> evaluateConditionalPresent(rule, signal, context, config);
            case "equals", "must_equal" -> evaluateEquals(rule, signal, config);
            default -> Optional.empty();
        };
    }

    private Optional<ViolationDraft> evaluateMustBePresent(
            AgentOpsSignalQualityRule rule,
            RunInspectorResponse.SignalValueDto signal
    ) {
        if (hasValue(signal)) {
            return Optional.empty();
        }
        return violation(
                rule,
                null,
                "значение присутствует",
                "Сигнал " + rule.getSignalCode() + " обязателен, но отсутствует"
        );
    }

    private Optional<ViolationDraft> evaluateGte(
            AgentOpsSignalQualityRule rule,
            RunInspectorResponse.SignalValueDto signal,
            Map<String, Object> config
    ) {
        BigDecimal threshold = number(firstPresent(config, "threshold", "min", "value"));
        if (threshold == null) {
            threshold = BigDecimal.ZERO;
        }
        BigDecimal actual = numericValue(signal);
        if (actual == null || actual.compareTo(threshold) >= 0) {
            return Optional.empty();
        }
        return violation(
                rule,
                actual,
                ">=" + threshold,
                "Сигнал " + rule.getSignalCode() + " должен быть >= " + threshold
        );
    }

    private Optional<ViolationDraft> evaluateLteSignal(
            AgentOpsSignalQualityRule rule,
            RunInspectorResponse.SignalValueDto signal,
            Map<String, RunInspectorResponse.SignalValueDto> signals,
            Map<String, Object> config
    ) {
        String otherSignalCode = stringValue(firstPresent(config, "otherSignal", "other_signal", "maxSignal", "max_signal"));
        BigDecimal actual = numericValue(signal);
        BigDecimal expected = numericValue(signals.get(normalize(otherSignalCode)));
        if (actual == null || expected == null || actual.compareTo(expected) <= 0) {
            return Optional.empty();
        }
        return violation(
                rule,
                actual,
                "<= " + defaultString(otherSignalCode, "другой сигнал") + valueSuffix(expected),
                "Сигнал " + rule.getSignalCode() + " должен быть <= " + defaultString(otherSignalCode, "другой сигнал")
        );
    }

    private Optional<ViolationDraft> evaluateModelPricing(
            AgentOpsSignalQualityRule rule,
            RunInspectorResponse.SignalValueDto signal,
            Map<String, RunInspectorResponse.SignalValueDto> signals,
            Map<String, Object> config
    ) {
        BigDecimal actual = numericValue(signal);
        if (actual == null) {
            return Optional.empty();
        }
        BigDecimal min = number(firstPresent(config, "min", "minInclusive"));
        BigDecimal max = number(firstPresent(config, "max", "maxInclusive"));

        if (min == null || max == null) {
            PricingRange range = pricingRange(signals, config);
            min = range.min();
            max = range.max();
        }

        if (min == null || max == null) {
            return Optional.empty();
        }
        if (actual.compareTo(min) >= 0 && actual.compareTo(max) <= 0) {
            return Optional.empty();
        }

        String expected = min == null || max == null
                ? "значение согласно тарифам модели"
                : "$" + min + "-$" + max;
        return violation(
                rule,
                actual,
                expected,
                "Сигнал " + rule.getSignalCode() + " должен соответствовать тарифам модели"
        );
    }

    private Optional<ViolationDraft> evaluateEquals(
            AgentOpsSignalQualityRule rule,
            RunInspectorResponse.SignalValueDto signal,
            Map<String, Object> config
    ) {
        Object expected = firstPresent(config, "expected", "equals", "value");
        if (!config.containsKey("expected") && !config.containsKey("equals") && !config.containsKey("value")) {
            expected = Boolean.TRUE;
        }
        Object actual = signalValue(signal);
        if (valueMatches(actual, expected)) {
            return Optional.empty();
        }
        return violation(
                rule,
                actual,
                expected,
                "Сигнал " + rule.getSignalCode() + " должен равняться " + expected
        );
    }

    @SuppressWarnings("unchecked")
    private Optional<ViolationDraft> evaluateConditionalPresent(
            AgentOpsSignalQualityRule rule,
            RunInspectorResponse.SignalValueDto signal,
            Map<String, Object> context,
            Map<String, Object> config
    ) {
        Object whenValue = config.get("when");
        if (!(whenValue instanceof Map<?, ?> rawWhen)) {
            return Optional.empty();
        }
        Map<String, Object> when = rawWhen.entrySet().stream()
                .filter(entry -> entry.getKey() != null)
                .collect(Collectors.toMap(entry -> entry.getKey().toString(), Map.Entry::getValue, (left, right) -> left));
        boolean applies = conditionApplies(when, context);
        if (!applies || hasValue(signal)) {
            return Optional.empty();
        }
        return violation(
                rule,
                null,
                "присутствует при условии " + when,
                "Сигнал " + rule.getSignalCode() + " обязателен для этого контекста запуска"
        );
    }

    private boolean conditionApplies(Map<String, Object> when, Map<String, Object> context) {
        String contextKey = stringValue(firstPresent(when, "contextKey", "context_key", "key"));
        if (contextKey != null) {
            Object actual = contextValue(context, contextKey);
            Object expected = firstPresent(when, "equals", "value", "expected");
            return valueMatches(actual, expected);
        }
        String signalCode = stringValue(firstPresent(when, "signalCode", "signal_code", "signal"));
        if (signalCode != null) {
            Object actual = contextValue(context, signalCode);
            Object expected = firstPresent(when, "equals", "value", "expected");
            return valueMatches(actual, expected);
        }
        return false;
    }

    private PricingRange pricingRange(
            Map<String, RunInspectorResponse.SignalValueDto> signals,
            Map<String, Object> config
    ) {
        String promptSignal = defaultString(
                stringValue(firstPresent(config, "promptTokensSignal", "prompt_tokens_signal")),
                "prompt_tokens"
        );
        String completionSignal = defaultString(
                stringValue(firstPresent(config, "completionTokensSignal", "completion_tokens_signal")),
                "completion_tokens"
        );
        String pricingSignal = defaultString(
                stringValue(firstPresent(config, "pricingSignal", "pricing_signal")),
                "model_pricing"
        );
        BigDecimal promptTokens = numericValue(signals.get(normalize(promptSignal)));
        BigDecimal completionTokens = numericValue(signals.get(normalize(completionSignal)));
        BigDecimal pricing = numericValue(signals.get(normalize(pricingSignal)));
        if (promptTokens == null || completionTokens == null || pricing == null) {
            return new PricingRange(null, null);
        }
        BigDecimal expected = promptTokens.add(completionTokens).multiply(pricing);
        BigDecimal tolerancePercent = number(firstPresent(config, "tolerancePercent", "tolerance_percent"));
        if (tolerancePercent == null) {
            tolerancePercent = BigDecimal.valueOf(5);
        }
        BigDecimal tolerance = expected.multiply(tolerancePercent)
                .divide(BigDecimal.valueOf(100), 8, RoundingMode.HALF_UP);
        return new PricingRange(
                expected.subtract(tolerance).max(BigDecimal.ZERO).setScale(6, RoundingMode.HALF_UP),
                expected.add(tolerance).setScale(6, RoundingMode.HALF_UP)
        );
    }

    private Optional<ViolationDraft> violation(
            AgentOpsSignalQualityRule rule,
            Object actual,
            Object expected,
            String message
    ) {
        return Optional.of(ViolationDraft.builder()
                .rule(rule)
                .actualValue(actual)
                .expectedValue(expected)
                .message(message)
                .build());
    }

    private Map<String, Object> safeConfig(AgentOpsSignalQualityRule rule) {
        try {
            return jsonService.toMap(rule.getConditionConfig());
        } catch (RuntimeException ignored) {
            return Map.of();
        }
    }

    private boolean hasValue(RunInspectorResponse.SignalValueDto signal) {
        return signal != null && (signal.numericValue() != null || signal.value() != null);
    }

    private Object signalValue(RunInspectorResponse.SignalValueDto signal) {
        if (signal == null) {
            return null;
        }
        if (signal.value() != null) {
            return signal.value();
        }
        return signal.numericValue();
    }

    private BigDecimal numericValue(RunInspectorResponse.SignalValueDto signal) {
        if (signal == null) {
            return null;
        }
        if (signal.numericValue() != null) {
            return signal.numericValue();
        }
        return number(signal.value());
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
        if (value instanceof Map<?, ?> map && map.containsKey("value")) {
            return number(map.get("value"));
        }
        try {
            return new BigDecimal(value.toString().replace(",", "").trim());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Object contextValue(Map<String, Object> context, String key) {
        if (context == null || key == null) {
            return null;
        }
        List<String> variants = List.of(key, snakeToCamel(key), camelToSnake(key), key.replace("_", ""));
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            for (String variant : variants) {
                if (variant.equalsIgnoreCase(entry.getKey())) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    private boolean valueMatches(Object actual, Object expected) {
        if (expected == null) {
            return actual != null;
        }
        if (actual == null) {
            return false;
        }
        if (expected instanceof Boolean expectedBool) {
            if (actual instanceof Boolean actualBool) {
                return actualBool.equals(expectedBool);
            }
            return Boolean.toString(expectedBool).equalsIgnoreCase(actual.toString());
        }
        return expected.toString().equalsIgnoreCase(actual.toString());
    }

    private Object firstPresent(Map<String, Object> values, String... keys) {
        if (values == null || keys == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && values.containsKey(key)) {
                return values.get(key);
            }
        }
        return null;
    }

    private String valueSuffix(BigDecimal value) {
        return value == null ? "" : " (" + value + ")";
    }

    private String stringValue(Object value) {
        return value == null ? null : value.toString();
    }

    private String defaultString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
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

    private String camelToSnake(String value) {
        if (value == null) {
            return "";
        }
        return value.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT);
    }

    @Builder
    public record ViolationDraft(
            AgentOpsSignalQualityRule rule,
            Object actualValue,
            Object expectedValue,
            String message
    ) {
    }

    private record PricingRange(
            BigDecimal min,
            BigDecimal max
    ) {
    }
}
