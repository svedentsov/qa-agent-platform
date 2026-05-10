package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunSuspiciousValueServiceTest {

    private final RunSuspiciousValueService service = new RunSuspiciousValueService();

    @Test
    void shouldIgnoreNumericSignalWithoutConfiguredThresholds() {
        RunInspectorResponse.SignalValueDto signal = signal("latency_ms", 10_000, BigDecimal.valueOf(10_000), Map.of());

        List<RunInspectorResponse.SuspiciousValueDto> values = service.detect(List.of(signal), List.of());

        assertTrue(values.isEmpty());
    }

    @Test
    void shouldDetectNumericSignalFromSignalThresholds() {
        RunInspectorResponse.SignalValueDto signal = signal(
                "latency_ms",
                1050,
                BigDecimal.valueOf(1050),
                Map.of("runInspector", Map.of(
                        "warning", 800,
                        "critical", 1000,
                        "comparison", "gte",
                        "unit", "мс",
                        "reason", "Задержка выше настроенного порога."
                ))
        );

        List<RunInspectorResponse.SuspiciousValueDto> values = service.detect(List.of(signal), List.of());

        assertEquals(1, values.size());
        assertEquals("latency_ms", values.getFirst().signalCode());
        assertEquals("high", values.getFirst().severity());
        assertEquals(0, values.getFirst().threshold().compareTo(BigDecimal.valueOf(1000)));
    }

    @Test
    void shouldDetectExpectedValueMismatchOnlyWhenConfigured() {
        RunInspectorResponse.SignalValueDto configured = signal(
                "structured_output",
                false,
                null,
                Map.of("runInspector", Map.of(
                        "expectedValue", true,
                        "unexpectedSeverity", "high",
                        "label", "Неожиданно"
                ))
        );
        RunInspectorResponse.SignalValueDto plain = signal("structured_output", false, null, Map.of());

        assertEquals(1, service.detect(List.of(configured), List.of()).size());
        assertTrue(service.detect(List.of(plain), List.of()).isEmpty());
    }

    @Test
    void shouldDetectToolDurationFromToolSignalThresholds() {
        UUID eventId = UUID.randomUUID();
        RunInspectorResponse.SignalValueDto toolSignal = signal(
                "tool_calls",
                List.of(Map.of("name", "search")),
                null,
                Map.of("runInspector", Map.of(
                        "durationWarningMs", 500,
                        "durationCriticalMs", 1000,
                        "unit", "мс"
                ))
        );
        RunInspectorResponse.ToolCallDto toolCall = RunInspectorResponse.ToolCallDto.builder()
                .id(eventId)
                .name("search")
                .durationMs(750L)
                .build();

        List<RunInspectorResponse.SuspiciousValueDto> values = service.detect(List.of(toolSignal), List.of(toolCall));

        assertEquals(1, values.size());
        assertEquals("medium", values.getFirst().severity());
        assertEquals(eventId, values.getFirst().traceEventId());
        assertEquals(0, values.getFirst().threshold().compareTo(BigDecimal.valueOf(500)));
    }

    private RunInspectorResponse.SignalValueDto signal(
            String code,
            Object value,
            BigDecimal numericValue,
            Map<String, Object> qualityThresholds
    ) {
        return RunInspectorResponse.SignalValueDto.builder()
                .code(code)
                .displayName(code)
                .signalType("raw")
                .value(value)
                .numericValue(numericValue)
                .unit(null)
                .qualityThresholds(qualityThresholds)
                .usedMetricCodes(List.of())
                .provenance(Map.of())
                .build();
    }
}
