package com.svedentsov.qa.agentops.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityCheckResponse;
import com.svedentsov.qa.agentops.api.dto.response.SignalQualityViolationResponse;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RunTriggeredCheckService {

    private static final TypeReference<List<ScoringSimulationResponse.HardGateResultDto>> HARD_GATE_LIST =
            new TypeReference<>() {
            };

    private final AgentOpsJsonService jsonService;

    public RunTriggeredCheckService(AgentOpsJsonService jsonService) {
        this.jsonService = jsonService;
    }

    public List<RunInspectorResponse.TriggeredCheckDto> buildTriggeredChecks(
            Optional<AgentOpsScorecard> scorecard,
            SignalQualityCheckResponse signalQualityCheck,
            List<RunInspectorResponse.MetricImpactDto> metrics
    ) {
        Map<String, RunInspectorResponse.MetricImpactDto> metricsByCode = metricMap(metrics);
        Map<String, RunInspectorResponse.TriggeredCheckDto> result = new LinkedHashMap<>();

        if (signalQualityCheck != null && signalQualityCheck.violations() != null) {
            for (SignalQualityViolationResponse violation : signalQualityCheck.violations()) {
                RunInspectorResponse.MetricImpactDto metric = firstMetric(violation.metricCodes(), metricsByCode);
                RunInspectorResponse.TriggeredCheckDto check = RunInspectorResponse.TriggeredCheckDto.builder()
                        .code(violation.ruleCode())
                        .name(firstNonBlank(violation.ruleName(), violation.ruleCode()))
                        .source("signal_quality")
                        .severity(violation.severity())
                        .status("failed")
                        .badgeLabel("Нарушение")
                        .description(translateKnownDescription(violation.message()))
                        .signalCode(violation.signalCode())
                        .metricCode(metric == null ? firstMetricCode(violation.metricCodes()) : metric.metricCode())
                        .actualValue(violation.actualValue())
                        .expectedValue(violation.expectedValue())
                        .scoreImpact(metric == null ? null : metric.contribution())
                        .checkId(signalQualityCheck.id())
                        .ruleId(violation.ruleId())
                        .build();
                result.putIfAbsent(normalize("signal_quality:" + check.code()), check);
            }
        }

        for (ScoringSimulationResponse.HardGateResultDto gate : hardGateResults(scorecard)) {
            if (gate.passed()) {
                continue;
            }
            RunInspectorResponse.MetricImpactDto metric = gate.metricCode() == null ? null : metricsByCode.get(normalize(gate.metricCode()));
            RunInspectorResponse.TriggeredCheckDto check = RunInspectorResponse.TriggeredCheckDto.builder()
                    .code(firstNonBlank(gate.metricCode(), gate.groupCode(), "hard_gate") + "_hard_gate")
                    .name(firstNonBlank(gate.metricName(), gate.groupName(), "Жёсткая проверка"))
                    .source("hard_gate")
                    .severity("critical")
                    .status(firstNonBlank(gate.status(), "failed"))
                    .badgeLabel("Нарушение")
                    .description(firstNonBlank(
                            translateKnownDescription(gate.reason()),
                            "Порог жёсткой проверки не пройден."
                    ))
                    .metricCode(gate.metricCode())
                    .actualValue(firstNonNull(gate.actualValue(), gate.rawValue()))
                    .expectedValue(gate.thresholdLabel() == null ? gate.failThreshold() : gate.thresholdLabel())
                    .scoreImpact(metric == null ? null : metric.contribution())
                    .build();
            result.putIfAbsent(normalize("hard_gate:" + check.code()), check);
        }

        return new ArrayList<>(result.values());
    }

    public boolean hasBlockingViolation(List<RunInspectorResponse.TriggeredCheckDto> checks) {
        return (checks == null ? List.<RunInspectorResponse.TriggeredCheckDto>of() : checks).stream()
                .anyMatch(check -> {
                    String severity = normalize(check.severity());
                    String status = normalize(check.status());
                    return severity.contains("critical") || status.contains("fail") || status.contains("block");
                });
    }

    private List<ScoringSimulationResponse.HardGateResultDto> hardGateResults(Optional<AgentOpsScorecard> scorecard) {
        return scorecard
                .map(AgentOpsScorecard::getHardGateResults)
                .map(json -> jsonService.read(json, HARD_GATE_LIST, List.<ScoringSimulationResponse.HardGateResultDto>of()))
                .orElse(List.of());
    }

    private Map<String, RunInspectorResponse.MetricImpactDto> metricMap(List<RunInspectorResponse.MetricImpactDto> metrics) {
        return (metrics == null ? List.<RunInspectorResponse.MetricImpactDto>of() : metrics).stream()
                .filter(metric -> metric.metricCode() != null && !metric.metricCode().isBlank())
                .collect(Collectors.toMap(
                        metric -> normalize(metric.metricCode()),
                        Function.identity(),
                        (left, right) -> left,
                        LinkedHashMap::new
                ));
    }

    private RunInspectorResponse.MetricImpactDto firstMetric(
            List<String> metricCodes,
            Map<String, RunInspectorResponse.MetricImpactDto> metricsByCode
    ) {
        for (String metricCode : metricCodes == null ? List.<String>of() : metricCodes) {
            RunInspectorResponse.MetricImpactDto metric = metricsByCode.get(normalize(metricCode));
            if (metric != null) {
                return metric;
            }
        }
        return null;
    }

    private String firstMetricCode(List<String> metricCodes) {
        return metricCodes == null || metricCodes.isEmpty() ? null : metricCodes.getFirst();
    }

    @SafeVarargs
    private <T> T firstNonNull(T... values) {
        for (T value : values) {
            if (value != null) {
                return value;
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

    private String translateKnownDescription(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return switch (value) {
            case "Structured output is required." -> "Требуется структурированный вывод.";
            case "Structured output is required before schema-sensitive quality metrics are trusted." ->
                    "Структурированный вывод обязателен перед расчётом метрик, зависящих от схемы ответа.";
            case "Hard gate threshold was not passed." -> "Порог жёсткой проверки не пройден.";
            default -> value;
        };
    }
}
