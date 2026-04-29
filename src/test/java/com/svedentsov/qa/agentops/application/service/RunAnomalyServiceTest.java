package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunAnomalyServiceTest {

    private final RunAnomalyService service = new RunAnomalyService();

    @Test
    void shouldDetectMetricStatusAnomaliesFromScoringResultsOnly() {
        List<RunInspectorResponse.SignalValueDto> signals = List.of(
                signal("response_time", BigDecimal.valueOf(1450)),
                signal("cost_score", BigDecimal.valueOf(0.54)),
                signal("confidence_score", BigDecimal.valueOf(0.62)),
                signal("tool_efficiency_score", BigDecimal.valueOf(0.60))
        );
        List<RunInspectorResponse.MetricImpactDto> metrics = List.of(
                metric("responsiveness", "warn"),
                metric("quality_grounding", "fail")
        );
        List<RunInspectorResponse.ToolCallDto> toolCalls = List.of(RunInspectorResponse.ToolCallDto.builder()
                .name("get_order_info")
                .status("success")
                .durationMs(1300L)
                .build());

        List<RunInspectorResponse.RunAnomalyDto> anomalies = service.detect(signals, metrics, toolCalls);

        assertFalse(hasCode(anomalies, "response_time_high"));
        assertFalse(hasCode(anomalies, "cost_score_low"));
        assertFalse(hasCode(anomalies, "confidence_score_low"));
        assertFalse(hasCode(anomalies, "tool_efficiency_low"));
        assertFalse(hasCode(anomalies, "tool_call_slow"));
        assertTrue(hasCode(anomalies, "metric_responsiveness_risk"));
        assertTrue(hasCode(anomalies, "metric_quality_grounding_risk"));
        assertEquals(BigDecimal.valueOf(-0.090000).setScale(6), find(anomalies, "metric_responsiveness_risk").scoreImpact());
    }

    private RunInspectorResponse.SignalValueDto signal(String code, BigDecimal value) {
        return RunInspectorResponse.SignalValueDto.builder()
                .code(code)
                .signalType("raw")
                .numericValue(value)
                .usedMetricCodes(List.of())
                .build();
    }

    private RunInspectorResponse.MetricImpactDto metric(String code, String status) {
        return RunInspectorResponse.MetricImpactDto.builder()
                .metricCode(code)
                .normalizedScore(BigDecimal.valueOf(0.55))
                .weightPercent(BigDecimal.valueOf(0.20))
                .contribution(BigDecimal.valueOf(0.11))
                .status(status)
                .signalCodes(List.of())
                .build();
    }

    private boolean hasCode(List<RunInspectorResponse.RunAnomalyDto> anomalies, String code) {
        return anomalies.stream().anyMatch(anomaly -> code.equals(anomaly.code()));
    }

    private RunInspectorResponse.RunAnomalyDto find(List<RunInspectorResponse.RunAnomalyDto> anomalies, String code) {
        return anomalies.stream()
                .filter(anomaly -> code.equals(anomaly.code()))
                .findFirst()
                .orElseThrow();
    }
}
