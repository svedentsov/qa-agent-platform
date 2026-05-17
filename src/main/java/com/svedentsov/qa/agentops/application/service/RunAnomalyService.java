package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class RunAnomalyService {

    public List<RunInspectorResponse.RunAnomalyDto> detect(
            List<RunInspectorResponse.SignalValueDto> signals,
            List<RunInspectorResponse.MetricImpactDto> metrics,
            List<RunInspectorResponse.ToolCallDto> toolCalls
    ) {
        List<RunInspectorResponse.RunAnomalyDto> anomalies = new ArrayList<>();
        addMetricStatusAnomalies(anomalies, metrics);
        return anomalies.stream()
                .sorted(Comparator.comparingInt(this::severityRank))
                .toList();
    }

    private void addMetricStatusAnomalies(
            List<RunInspectorResponse.RunAnomalyDto> anomalies,
            List<RunInspectorResponse.MetricImpactDto> metrics
    ) {
        for (RunInspectorResponse.MetricImpactDto metric : metrics == null ? List.<RunInspectorResponse.MetricImpactDto>of() : metrics) {
            String status = normalize(metric.status());
            if (!status.contains("warn") && !status.contains("fail") && !status.contains("block")) {
                continue;
            }
            anomalies.add(anomaly(
                    "metric_" + normalizedCode(metric.metricCode()) + "_risk",
                    "Статус метрики требует внимания",
                    null,
                    metric.metricCode(),
                    status.contains("fail") || status.contains("block") ? "high" : "medium",
                    metric.normalizedScore(),
                    null,
                    null,
                    metricContributionLoss(metric),
                    null,
                    "Статус метрики для этого запуска: " + metric.status() + "."
            ));
        }
    }

    private BigDecimal metricContributionLoss(RunInspectorResponse.MetricImpactDto metric) {
        if (metric == null || hasText(metric.missingDataReason())
                || metric.weightPercent() == null || metric.contribution() == null) {
            return null;
        }
        BigDecimal loss = metric.contribution().subtract(normalizeWeight(metric.weightPercent()));
        if (loss.compareTo(BigDecimal.ZERO) >= 0) {
            return null;
        }
        return loss;
    }

    private RunInspectorResponse.RunAnomalyDto anomaly(
            String code,
            String title,
            String signalCode,
            String metricCode,
            String severity,
            BigDecimal actualValue,
            BigDecimal thresholdValue,
            BigDecimal baselineValue,
            BigDecimal scoreImpact,
            BigDecimal confidenceImpact,
            String explanation
    ) {
        return RunInspectorResponse.RunAnomalyDto.builder()
                .code(code)
                .title(title)
                .signalCode(signalCode)
                .metricCode(metricCode)
                .severity(severity)
                .actualValue(scale(actualValue))
                .thresholdValue(scale(thresholdValue))
                .baselineValue(scale(baselineValue))
                .scoreImpact(scale(scoreImpact))
                .confidenceImpact(scale(confidenceImpact))
                .explanation(explanation)
                .build();
    }

    private BigDecimal normalizeWeight(BigDecimal weight) {
        if (weight.compareTo(BigDecimal.ONE) > 0) {
            return weight.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        return weight;
    }

    private BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(6, RoundingMode.HALF_UP);
    }

    private int severityRank(RunInspectorResponse.RunAnomalyDto anomaly) {
        String severity = normalize(anomaly.severity());
        if (severity.contains("high")) {
            return 0;
        }
        if (severity.contains("medium")) {
            return 1;
        }
        return 2;
    }

    private String normalizedCode(String value) {
        String normalized = normalize(value).replaceAll("[^a-z0-9_]+", "_");
        return normalized.isBlank() ? "anomaly" : normalized;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
