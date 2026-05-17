package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RunSuspiciousValueService {

    private static final List<String> WARNING_THRESHOLD_KEYS = List.of(
            "suspiciousWarning",
            "warning",
            "warningThreshold",
            "attentionThreshold",
            "operationalWarning",
            "budgetWarning",
            "maxWarning",
            "minWarning"
    );
    private static final List<String> CRITICAL_THRESHOLD_KEYS = List.of(
            "suspiciousCritical",
            "critical",
            "criticalThreshold",
            "high",
            "highThreshold",
            "operationalCritical",
            "budgetCritical",
            "maxCritical",
            "minCritical"
    );
    private static final List<String> TOOL_WARNING_THRESHOLD_KEYS = List.of(
            "durationWarningMs",
            "toolDurationWarningMs",
            "toolCallDurationWarningMs",
            "warningDurationMs",
            "suspiciousDurationWarningMs"
    );
    private static final List<String> TOOL_CRITICAL_THRESHOLD_KEYS = List.of(
            "durationCriticalMs",
            "toolDurationCriticalMs",
            "toolCallDurationCriticalMs",
            "criticalDurationMs",
            "suspiciousDurationCriticalMs"
    );

    public List<RunInspectorResponse.SuspiciousValueDto> detect(
            List<RunInspectorResponse.SignalValueDto> signals,
            List<RunInspectorResponse.ToolCallDto> toolCalls
    ) {
        Map<String, RunInspectorResponse.SignalValueDto> signalsByCode = signalMap(signals);
        Map<String, RunInspectorResponse.SuspiciousValueDto> result = new LinkedHashMap<>();

        for (RunInspectorResponse.SignalValueDto signal : signals == null ? List.<RunInspectorResponse.SignalValueDto>of() : signals) {
            SignalReading reading = reading(signal, signal.code());
            Map<String, Object> config = runInspectorConfig(signal);
            addExpectedValueSuspicion(result, reading, config);
            addThresholdSuspicion(result, reading, config, WARNING_THRESHOLD_KEYS, CRITICAL_THRESHOLD_KEYS);
        }
        addToolDurationSuspicions(result, toolCalls, toolThresholdConfig(signalsByCode));

        return new ArrayList<>(result.values());
    }

    private void addThresholdSuspicion(
            Map<String, RunInspectorResponse.SuspiciousValueDto> result,
            SignalReading reading,
            Map<String, Object> config,
            List<String> warningKeys,
            List<String> criticalKeys
    ) {
        if (reading == null || config.isEmpty()) {
            return;
        }
        Thresholds thresholds = thresholds(config, warningKeys, criticalKeys);
        if (!thresholds.configured()) {
            return;
        }
        Object displayValue = configuredValue(reading.value(), config);
        BigDecimal actual = number(displayValue);
        if (actual == null) {
            actual = reading.numericValue();
            if (displayValue == null || displayValue instanceof Map<?, ?>) {
                displayValue = actual;
            }
        }
        if (actual == null) {
            return;
        }
        boolean lowerIsSuspicious = lowerIsSuspicious(config);
        BigDecimal warningThreshold = thresholds.warning() == null ? thresholds.critical() : thresholds.warning();
        if (warningThreshold == null || !crosses(actual, warningThreshold, lowerIsSuspicious)) {
            return;
        }
        boolean high = thresholds.critical() != null && crosses(actual, thresholds.critical(), lowerIsSuspicious);
        BigDecimal threshold = high ? thresholds.critical() : warningThreshold;
        result.putIfAbsent(normalize(reading.code()), RunInspectorResponse.SuspiciousValueDto.builder()
                .signalCode(reading.code())
                .displayName(reading.displayName())
                .value(displayValue)
                .unit(firstNonBlank(firstText(config, "unit", "thresholdUnit"), reading.unit()))
                .severity(high ? "high" : "medium")
                .label(label(config, high, lowerIsSuspicious))
                .threshold(threshold)
                .reason(firstNonBlank(
                        firstText(config, "reason", "suspiciousReason", "thresholdReason"),
                        lowerIsSuspicious
                                ? "Значение сигнала ниже настроенного порога внимания."
                                : "Значение сигнала выше настроенного порога внимания."
                ))
                .traceEventId(reading.traceEventId())
                .build());
    }

    private void addExpectedValueSuspicion(
            Map<String, RunInspectorResponse.SuspiciousValueDto> result,
            SignalReading reading,
            Map<String, Object> config
    ) {
        if (reading == null || config.isEmpty()) {
            return;
        }
        Object expected = firstPresent(config, "expectedValue", "expected", "mustEqual", "equals");
        if (expected == null) {
            return;
        }
        Object actual = configuredValue(reading.value(), config);
        if (valuesEqual(actual, expected)) {
            return;
        }
        String severity = firstNonBlank(firstText(config, "unexpectedSeverity", "severity"), "high");
        result.putIfAbsent(normalize(reading.code()), RunInspectorResponse.SuspiciousValueDto.builder()
                .signalCode(reading.code())
                .displayName(reading.displayName())
                .value(actual)
                .unit(firstNonBlank(firstText(config, "unit", "thresholdUnit"), reading.unit()))
                .severity(severity)
                .label(firstNonBlank(firstText(config, "unexpectedLabel", "label", "badgeLabel"), "Неожиданно"))
                .threshold(number(expected))
                .reason(firstNonBlank(
                        firstText(config, "reason", "unexpectedReason", "suspiciousReason"),
                        "Значение сигнала не соответствует настроенному ожидаемому значению."
                ))
                .traceEventId(reading.traceEventId())
                .build());
    }

    private void addToolDurationSuspicions(
            Map<String, RunInspectorResponse.SuspiciousValueDto> result,
            List<RunInspectorResponse.ToolCallDto> toolCalls,
            Map<String, Object> config
    ) {
        if (config.isEmpty()) {
            return;
        }
        Thresholds thresholds = thresholds(config, TOOL_WARNING_THRESHOLD_KEYS, TOOL_CRITICAL_THRESHOLD_KEYS);
        if (!thresholds.configured()) {
            return;
        }
        BigDecimal warningThreshold = thresholds.warning() == null ? thresholds.critical() : thresholds.warning();
        if (warningThreshold == null) {
            return;
        }
        for (RunInspectorResponse.ToolCallDto toolCall : toolCalls == null ? List.<RunInspectorResponse.ToolCallDto>of() : toolCalls) {
            if (toolCall.durationMs() == null) {
                continue;
            }
            BigDecimal duration = BigDecimal.valueOf(toolCall.durationMs());
            if (!crosses(duration, warningThreshold, false)) {
                continue;
            }
            boolean high = thresholds.critical() != null && crosses(duration, thresholds.critical(), false);
            BigDecimal threshold = high ? thresholds.critical() : warningThreshold;
            String code = "tool_call." + firstNonBlank(toolCall.name(), toolCall.id() == null ? null : toolCall.id().toString(), "duration") + ".duration_ms";
            result.putIfAbsent(normalize(code), RunInspectorResponse.SuspiciousValueDto.builder()
                    .signalCode(code)
                    .displayName(firstNonBlank(toolCall.name(), "Длительность вызова инструмента"))
                    .value(duration.setScale(0, RoundingMode.HALF_UP))
                    .unit(firstNonBlank(firstText(config, "unit", "thresholdUnit"), "ms"))
                    .severity(high ? "high" : "medium")
                    .label(label(config, high, false))
                    .threshold(threshold)
                    .reason(firstNonBlank(
                            firstText(config, "durationReason", "reason", "suspiciousReason"),
                            "Длительность вызова инструмента выше настроенного операционного бюджета."
                    ))
                    .traceEventId(toolCall.id())
                    .build());
        }
    }

    private Map<String, RunInspectorResponse.SignalValueDto> signalMap(List<RunInspectorResponse.SignalValueDto> signals) {
        return (signals == null ? List.<RunInspectorResponse.SignalValueDto>of() : signals).stream()
                .filter(signal -> signal.code() != null && !signal.code().isBlank())
                .collect(Collectors.toMap(
                        signal -> normalize(signal.code()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private Map<String, Object> toolThresholdConfig(Map<String, RunInspectorResponse.SignalValueDto> signalsByCode) {
        for (String code : List.of("tool_calls", "tool_results", "tool_call_duration_ms")) {
            RunInspectorResponse.SignalValueDto signal = signalsByCode.get(normalize(code));
            Map<String, Object> config = runInspectorConfig(signal);
            if (!config.isEmpty()) {
                return config;
            }
        }
        return Map.of();
    }

    private Map<String, Object> runInspectorConfig(RunInspectorResponse.SignalValueDto signal) {
        if (signal == null) {
            return Map.of();
        }
        Map<String, Object> merged = new LinkedHashMap<>();
        merged.putAll(safeMap(signal.qualityThresholds()));
        merged.putAll(safeMap(signal.provenance()));
        return expandedConfig(merged);
    }

    private Map<String, Object> expandedConfig(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>(source);
        for (String key : List.of("runInspector", "inspector", "suspicious", "thresholds", "qualityThresholds")) {
            Object nested = firstPresent(source, key);
            if (nested instanceof Map<?, ?> map) {
                result.putAll(safeMap(map));
            }
        }
        return result;
    }

    private Thresholds thresholds(Map<String, Object> config, List<String> warningKeys, List<String> criticalKeys) {
        BigDecimal warning = firstNumber(config, warningKeys);
        BigDecimal critical = firstNumber(config, criticalKeys);
        return new Thresholds(warning, critical);
    }

    private BigDecimal firstNumber(Map<String, Object> config, List<String> keys) {
        for (String key : keys) {
            BigDecimal number = number(firstPresent(config, key));
            if (number != null) {
                return number;
            }
        }
        return null;
    }

    private Object configuredValue(Object value, Map<String, Object> config) {
        String key = firstText(config, "valueKey", "valuePath", "field", "metricKey");
        if (key == null || key.isBlank()) {
            return value;
        }
        Object nested = valueFromMap(value, key);
        return nested == null ? value : nested;
    }

    private Object valueFromMap(Object value, String key) {
        if (!(value instanceof Map<?, ?> map) || key == null || key.isBlank()) {
            return null;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null && key.equalsIgnoreCase(entry.getKey().toString())) {
                return entry.getValue();
            }
        }
        return null;
    }

    private boolean lowerIsSuspicious(Map<String, Object> config) {
        String comparison = firstText(config, "comparison", "operator", "direction", "suspiciousWhen");
        String normalized = comparison == null ? "" : comparison.trim().toLowerCase(Locale.ROOT);
        return normalized.contains("lte")
                || normalized.contains("below")
                || normalized.contains("less")
                || normalized.contains("min")
                || normalized.contains("higher_is_better");
    }

    private boolean crosses(BigDecimal actual, BigDecimal threshold, boolean lowerIsSuspicious) {
        if (actual == null || threshold == null) {
            return false;
        }
        return lowerIsSuspicious ? actual.compareTo(threshold) <= 0 : actual.compareTo(threshold) >= 0;
    }

    private String label(Map<String, Object> config, boolean high, boolean lowerIsSuspicious) {
        String configured = high
                ? firstText(config, "criticalLabel", "highLabel", "label", "badgeLabel")
                : firstText(config, "warningLabel", "mediumLabel", "label", "badgeLabel");
        if (configured != null && !configured.isBlank()) {
            return configured;
        }
        return lowerIsSuspicious ? "Низкое" : "Высокое";
    }

    private SignalReading reading(RunInspectorResponse.SignalValueDto signal, String fallbackCode) {
        Object value = signal.value() == null ? signal.numericValue() : signal.value();
        return new SignalReading(
                firstNonBlank(signal.code(), fallbackCode),
                firstNonBlank(signal.displayName(), signal.code(), fallbackCode),
                value,
                signal.numericValue() == null ? number(value) : signal.numericValue(),
                signal.unit(),
                traceEventId(signal.provenance())
        );
    }

    private UUID traceEventId(Map<String, Object> provenance) {
        Object raw = provenance == null ? null : firstPresent(provenance, "traceEventId", "sourceTraceEventId", "eventId");
        if (raw == null) {
            return null;
        }
        try {
            return UUID.fromString(raw.toString());
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Object firstPresent(Map<String, Object> values, String... keys) {
        if (values == null) {
            return null;
        }
        for (String key : keys) {
            if (key == null) {
                continue;
            }
            for (Map.Entry<String, Object> entry : values.entrySet()) {
                if (entry.getKey() != null && key.equalsIgnoreCase(entry.getKey()) && entry.getValue() != null) {
                    return entry.getValue();
                }
            }
        }
        return null;
    }

    private String firstText(Map<String, Object> values, String... keys) {
        Object value = firstPresent(values, keys);
        return value == null || value.toString().isBlank() ? null : value.toString();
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

    private boolean valuesEqual(Object actual, Object expected) {
        BigDecimal actualNumber = number(actual);
        BigDecimal expectedNumber = number(expected);
        if (actualNumber != null && expectedNumber != null) {
            return actualNumber.compareTo(expectedNumber) == 0;
        }
        Boolean actualBoolean = bool(actual);
        Boolean expectedBoolean = bool(expected);
        if (actualBoolean != null && expectedBoolean != null) {
            return actualBoolean.equals(expectedBoolean);
        }
        return actual != null && expected != null && actual.toString().trim().equalsIgnoreCase(expected.toString().trim());
    }

    private Boolean bool(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        if (value == null) {
            return null;
        }
        String normalized = value.toString().trim().toLowerCase(Locale.ROOT);
        if ("true".equals(normalized) || "1".equals(normalized) || "yes".equals(normalized)) {
            return true;
        }
        if ("false".equals(normalized) || "0".equals(normalized) || "no".equals(normalized)) {
            return false;
        }
        return null;
    }

    private Map<String, Object> safeMap(Map<?, ?> values) {
        if (values == null || values.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        values.forEach((key, value) -> {
            if (key != null) {
                result.put(key.toString(), value);
            }
        });
        return result;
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
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.]+", "_");
    }

    private record Thresholds(BigDecimal warning, BigDecimal critical) {

        private boolean configured() {
            return warning != null || critical != null;
        }
    }

    private record SignalReading(
            String code,
            String displayName,
            Object value,
            BigDecimal numericValue,
            String unit,
            UUID traceEventId
    ) {
    }
}
