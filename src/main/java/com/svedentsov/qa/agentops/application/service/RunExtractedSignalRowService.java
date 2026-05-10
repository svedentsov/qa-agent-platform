package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class RunExtractedSignalRowService {

    private static final int PREVIEW_LIMIT = 120;

    public List<RunInspectorResponse.ExtractedSignalRowDto> buildRows(
            List<RunInspectorResponse.SignalValueDto> signals,
            List<RunInspectorResponse.MetricImpactDto> metrics,
            List<RunInspectorResponse.TraceEventDto> traceEvents
    ) {
        Map<String, List<RunInspectorResponse.MetricImpactDto>> metricsBySignal = metricsBySignal(metrics);
        List<RunInspectorResponse.ExtractedSignalRowDto> rows = new ArrayList<>();
        for (RunInspectorResponse.SignalValueDto signal : safeSignals(signals)) {
            if (signal.code() == null || signal.code().isBlank()) {
                continue;
            }
            List<RunInspectorResponse.MetricImpactDto> linkedMetrics = metricsBySignal.getOrDefault(normalize(signal.code()), List.of());
            RunInspectorResponse.TraceEventDto sourceTrace = sourceTrace(signal, traceEvents);
            Map<String, Object> provenance = signal.provenance() == null ? Map.of() : signal.provenance();
            Object rawValue = signal.value() == null ? signal.numericValue() : signal.value();
            rows.add(RunInspectorResponse.ExtractedSignalRowDto.builder()
                    .id(signal.id())
                    .signalCode(signal.code())
                    .displayName(firstNonBlank(signal.displayName(), signal.code()))
                    .rawValue(rawValue)
                    .rawValuePreview(preview(rawValue))
                    .unit(firstNonBlank(signal.unit(), inferredUnit(rawValue), signal.signalType()))
                    .sourceEvent(sourceEvent(signal, sourceTrace))
                    .sourceTraceEventId(sourceTrace == null ? null : sourceTrace.id())
                    .extractionRule(extractionRule(signal, provenance))
                    .quality(quality(signal.qualityStatus()))
                    .qualityStatus(firstNonBlank(signal.qualityStatus(), "unknown"))
                    .usedMetricCodes(metricCodes(signal, linkedMetrics))
                    .usedMetricLabel(usedMetricLabel(linkedMetrics, signal.usedMetricCodes()))
                    .contribution(contribution(linkedMetrics))
                    .contributionLabel(contributionLabel(contribution(linkedMetrics)))
                    .payload(payload(signal, rawValue))
                    .provenance(provenance)
                    .build());
        }
        return rows.stream()
                .sorted(Comparator.comparingInt((RunInspectorResponse.ExtractedSignalRowDto row) -> signalRank(row.signalCode()))
                        .thenComparing(row -> normalize(row.signalCode())))
                .toList();
    }

    private Map<String, List<RunInspectorResponse.MetricImpactDto>> metricsBySignal(List<RunInspectorResponse.MetricImpactDto> metrics) {
        Map<String, List<RunInspectorResponse.MetricImpactDto>> result = new LinkedHashMap<>();
        for (RunInspectorResponse.MetricImpactDto metric : metrics == null ? List.<RunInspectorResponse.MetricImpactDto>of() : metrics) {
            for (String signalCode : metric.signalCodes() == null ? List.<String>of() : metric.signalCodes()) {
                if (signalCode != null && !signalCode.isBlank()) {
                    result.computeIfAbsent(normalize(signalCode), ignored -> new ArrayList<>()).add(metric);
                }
            }
        }
        return result;
    }

    private RunInspectorResponse.TraceEventDto sourceTrace(
            RunInspectorResponse.SignalValueDto signal,
            List<RunInspectorResponse.TraceEventDto> traceEvents
    ) {
        String code = signal.code();
        for (RunInspectorResponse.TraceEventDto event : traceEvents == null ? List.<RunInspectorResponse.TraceEventDto>of() : traceEvents) {
            if (contains(event.name(), code) || contains(event.eventType(), code) || contains(event.payload(), code)) {
                return event;
            }
        }
        return null;
    }

    private String sourceEvent(RunInspectorResponse.SignalValueDto signal, RunInspectorResponse.TraceEventDto sourceTrace) {
        Map<String, Object> provenance = signal.provenance() == null ? Map.of() : signal.provenance();
        String explicit = firstText(provenance, "sourceEvent", "source_event", "eventName", "eventType", "source");
        if (explicit != null) {
            return explicit;
        }
        if (sourceTrace != null) {
            return firstNonBlank(sourceTrace.name(), sourceTrace.eventType());
        }
        return firstNonBlank(signal.source(), "Выполнение");
    }

    private String extractionRule(RunInspectorResponse.SignalValueDto signal, Map<String, Object> provenance) {
        String explicit = firstText(provenance, "captureRule", "extractionRule", "transformationRule", "validationRule", "formula");
        if (explicit != null) {
            return explicit;
        }
        String code = normalize(signal.code());
        if (code.contains("prompt")) {
            return "capture.prompt";
        }
        if (code.contains("response")) {
            return "capture.response";
        }
        if (code.contains("tool_calls") || code.contains("tool_call")) {
            return "capture.tool_calls";
        }
        if (code.contains("tool_results") || code.contains("tool_result")) {
            return "capture.tool_results";
        }
        if (code.contains("citation")) {
            return "extract.citations";
        }
        if (code.contains("requirement") || code.contains("req_link")) {
            return "extract.req_links";
        }
        if (code.contains("latency")) {
            return "calc.latency";
        }
        if (code.contains("structured_output")) {
            return "validate.schema";
        }
        if ("derived".equalsIgnoreCase(signal.signalType())) {
            return firstNonBlank(signal.formula(), "derive.signal");
        }
        return "capture." + code;
    }

    private List<String> metricCodes(
            RunInspectorResponse.SignalValueDto signal,
            List<RunInspectorResponse.MetricImpactDto> linkedMetrics
    ) {
        List<String> result = new ArrayList<>();
        if (signal.usedMetricCodes() != null) {
            result.addAll(signal.usedMetricCodes());
        }
        linkedMetrics.stream()
                .map(RunInspectorResponse.MetricImpactDto::metricCode)
                .filter(Objects::nonNull)
                .forEach(result::add);
        return result.stream().filter(value -> value != null && !value.isBlank()).distinct().toList();
    }

    private String usedMetricLabel(List<RunInspectorResponse.MetricImpactDto> linkedMetrics, List<String> fallbackCodes) {
        if (linkedMetrics != null && !linkedMetrics.isEmpty()) {
            RunInspectorResponse.MetricImpactDto first = linkedMetrics.getFirst();
            String label = firstNonBlank(first.metricName(), first.metricCode());
            return linkedMetrics.size() == 1 ? label : label + " +" + (linkedMetrics.size() - 1);
        }
        if (fallbackCodes != null && !fallbackCodes.isEmpty()) {
            return fallbackCodes.getFirst();
        }
        return null;
    }

    private BigDecimal contribution(List<RunInspectorResponse.MetricImpactDto> linkedMetrics) {
        BigDecimal total = BigDecimal.ZERO;
        boolean hasValue = false;
        for (RunInspectorResponse.MetricImpactDto metric : linkedMetrics == null ? List.<RunInspectorResponse.MetricImpactDto>of() : linkedMetrics) {
            if (metric.contribution() != null) {
                total = total.add(metric.contribution());
                hasValue = true;
            }
        }
        return hasValue ? total.setScale(6, RoundingMode.HALF_UP) : null;
    }

    private String contributionLabel(BigDecimal contribution) {
        if (contribution == null) {
            return "0%";
        }
        BigDecimal percent = contribution;
        if (percent.abs().compareTo(BigDecimal.ONE) <= 0) {
            percent = percent.multiply(BigDecimal.valueOf(100));
        }
        String prefix = percent.compareTo(BigDecimal.ZERO) > 0 ? "+" : "";
        return prefix + percent.setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "%";
    }

    private BigDecimal quality(String qualityStatus) {
        String normalized = normalize(qualityStatus);
        BigDecimal parsedPercent = parsePercent(normalized);
        if (parsedPercent != null) {
            return parsedPercent;
        }
        if (normalized.contains("excellent")) {
            return BigDecimal.ONE;
        }
        if (normalized.contains("high") || normalized.contains("pass") || normalized.contains("success")) {
            return BigDecimal.valueOf(0.98);
        }
        if (normalized.contains("medium") || normalized.contains("warn")) {
            return BigDecimal.valueOf(0.85);
        }
        if (normalized.contains("low") || normalized.contains("fail") || normalized.contains("error")) {
            return BigDecimal.valueOf(0.60);
        }
        if (normalized.contains("missing") || normalized.contains("no_data")) {
            return BigDecimal.ZERO;
        }
        return null;
    }

    private BigDecimal parsePercent(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            String cleaned = value.replace("%", "").trim();
            BigDecimal number = new BigDecimal(cleaned);
            return number.compareTo(BigDecimal.ONE) > 0
                    ? number.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP)
                    : number;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Map<String, Object> payload(RunInspectorResponse.SignalValueDto signal, Object rawValue) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("value", rawValue);
        payload.put("unit", signal.unit());
        payload.put("source", signal.source());
        payload.put("signalType", signal.signalType());
        payload.put("qualityStatus", signal.qualityStatus());
        payload.put("usedMetricCodes", signal.usedMetricCodes() == null ? List.of() : signal.usedMetricCodes());
        payload.put("provenance", signal.provenance() == null ? Map.of() : signal.provenance());
        return payload;
    }

    private String preview(Object value) {
        if (value == null) {
            return "-";
        }
        String raw;
        if (value instanceof Map<?, ?> map) {
            raw = map.entrySet().stream()
                    .limit(5)
                    .map(entry -> "\"" + entry.getKey() + "\": " + entry.getValue())
                    .collect(Collectors.joining(", ", "{", map.size() > 5 ? ", ...}" : "}"));
        } else if (value instanceof Iterable<?> iterable) {
            List<String> values = new ArrayList<>();
            int count = 0;
            for (Object item : iterable) {
                count++;
                if (values.size() < 5) {
                    values.add(String.valueOf(item));
                }
            }
            raw = values.stream().collect(Collectors.joining(", ", "[", count > 5 ? ", ...]" : "]"));
        } else {
            raw = String.valueOf(value);
        }
        return raw.length() <= PREVIEW_LIMIT ? raw : raw.substring(0, PREVIEW_LIMIT - 3) + "...";
    }

    private String inferredUnit(Object value) {
        if (value instanceof Boolean) {
            return "логический";
        }
        if (value instanceof Number) {
            return "число";
        }
        if (value instanceof Map<?, ?> || value instanceof Iterable<?>) {
            return "JSON";
        }
        return null;
    }

    private int signalRank(String code) {
        String normalized = normalize(code);
        if (normalized.equals("prompt")) {
            return 10;
        }
        if (normalized.equals("response")) {
            return 20;
        }
        if (normalized.contains("tool_calls")) {
            return 30;
        }
        if (normalized.contains("tool_results")) {
            return 40;
        }
        if (normalized.contains("citation")) {
            return 50;
        }
        if (normalized.contains("requirement") || normalized.contains("req_link")) {
            return 60;
        }
        if (normalized.contains("reviewer") || normalized.contains("guardrail")) {
            return 70;
        }
        if (normalized.contains("token") || normalized.contains("cost") || normalized.contains("latency")) {
            return 80;
        }
        return 100;
    }

    private List<RunInspectorResponse.SignalValueDto> safeSignals(List<RunInspectorResponse.SignalValueDto> signals) {
        return signals == null ? List.of() : signals;
    }

    private boolean contains(Map<String, Object> payload, String needle) {
        return needle != null
                && payload != null
                && payload.toString().toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private boolean contains(String value, String needle) {
        return value != null && needle != null && value.toLowerCase(Locale.ROOT).contains(needle.toLowerCase(Locale.ROOT));
    }

    private String firstText(Map<String, Object> values, String... keys) {
        if (values == null) {
            return null;
        }
        for (String key : keys) {
            if (key != null && values.containsKey(key) && values.get(key) != null && !values.get(key).toString().isBlank()) {
                return values.get(key).toString();
            }
        }
        return null;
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
}
