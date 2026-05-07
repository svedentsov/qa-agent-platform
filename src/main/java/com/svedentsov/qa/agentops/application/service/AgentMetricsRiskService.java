package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Service
public class AgentMetricsRiskService {

    private static final String HIGHER_IS_BETTER = "higher_is_better";
    private static final String LOWER_IS_BETTER = "lower_is_better";

    public RiskResult analyze(List<MetricComparison> comparisons, int maxRisks, int maxMetrics) {
        List<Degradation> degradations = comparisons.stream()
                .filter(this::isComparable)
                .filter(this::isWorse)
                .map(this::toDegradation)
                .sorted(Comparator
                        .comparing((Degradation degradation) -> severityRank(degradation.severity())).reversed()
                        .thenComparing(Degradation::impact, Comparator.reverseOrder())
                        .thenComparing(degradation -> degradation.delta().abs(), Comparator.reverseOrder()))
                .toList();

        List<AgentMetricsDashboardResponse.DegradingMetricDto> degradingMetrics = degradations.stream()
                .limit(Math.max(maxMetrics, 0))
                .map(this::toDegradingMetric)
                .toList();

        List<AgentMetricsDashboardResponse.RiskDto> topRisks = degradations.stream()
                .limit(Math.max(maxRisks, 0))
                .map(this::toRisk)
                .toList();

        return new RiskResult(topRisks, degradingMetrics);
    }

    private boolean isComparable(MetricComparison comparison) {
        return comparison != null
                && comparison.currentValue() != null
                && comparison.baselineValue() != null
                && comparison.metricCode() != null
                && comparison.direction() != null;
    }

    private boolean isWorse(MetricComparison comparison) {
        int valueCompare = comparison.currentValue().compareTo(comparison.baselineValue());
        if (HIGHER_IS_BETTER.equalsIgnoreCase(comparison.direction())) {
            return valueCompare < 0;
        }
        if (LOWER_IS_BETTER.equalsIgnoreCase(comparison.direction())) {
            return valueCompare > 0;
        }
        return false;
    }

    private Degradation toDegradation(MetricComparison comparison) {
        BigDecimal delta = comparison.currentValue().subtract(comparison.baselineValue());
        BigDecimal relativeChange = relativeChange(delta.abs(), comparison.baselineValue().abs());
        String severity = severity(comparison.metricCode(), comparison.currentValue(), relativeChange);
        BigDecimal impact = comparison.impact() == null ? relativeChange : comparison.impact();
        return new Degradation(comparison, delta, relativeChange, impact, severity);
    }

    private AgentMetricsDashboardResponse.DegradingMetricDto toDegradingMetric(Degradation degradation) {
        MetricComparison comparison = degradation.comparison();
        return AgentMetricsDashboardResponse.DegradingMetricDto.builder()
                .metricCode(comparison.metricCode())
                .metricName(comparison.metricName())
                .scope(comparison.scope())
                .agentLevel(comparison.agentLevel())
                .currentValue(comparison.currentValue())
                .baselineValue(comparison.baselineValue())
                .delta(degradation.delta())
                .deltaDirection(deltaDirection(comparison.direction()))
                .severity(degradation.severity())
                .unit(comparison.unit())
                .build();
    }

    private AgentMetricsDashboardResponse.RiskDto toRisk(Degradation degradation) {
        MetricComparison comparison = degradation.comparison();
        return AgentMetricsDashboardResponse.RiskDto.builder()
                .title(riskTitle(comparison))
                .description(riskDescription(comparison, degradation.delta()))
                .severity(degradation.severity())
                .entityType(comparison.scope())
                .entityId(comparison.entityId() == null ? comparison.agentLevel() : comparison.entityId())
                .agentLevel(comparison.agentLevel())
                .metricCode(comparison.metricCode())
                .currentValue(comparison.currentValue())
                .baselineValue(comparison.baselineValue())
                .delta(degradation.delta())
                .build();
    }

    private String severity(String metricCode, BigDecimal currentValue, BigDecimal relativeChange) {
        String normalizedCode = metricCode.toLowerCase(Locale.ROOT);
        if ("hard_gate_violations".equals(normalizedCode) && currentValue.compareTo(BigDecimal.ZERO) > 0) {
            return "high";
        }
        if ("failure_count".equals(normalizedCode) && currentValue.compareTo(BigDecimal.valueOf(2)) >= 0) {
            return "high";
        }
        if ("p95_latency_sec".equals(normalizedCode) && currentValue.compareTo(BigDecimal.valueOf(3)) >= 0) {
            return "high";
        }
        if ("success_rate".equals(normalizedCode) && currentValue.compareTo(BigDecimal.valueOf(85)) < 0) {
            return "high";
        }
        if ("scenario_coverage".equals(normalizedCode) && currentValue.compareTo(BigDecimal.valueOf(80)) < 0) {
            return "high";
        }
        if ("drift_score".equals(normalizedCode) && currentValue.compareTo(BigDecimal.valueOf(0.2)) > 0) {
            return "high";
        }
        if ("failure_count".equals(normalizedCode) && currentValue.compareTo(BigDecimal.ZERO) > 0
                && relativeChange.compareTo(BigDecimal.valueOf(20)) >= 0) {
            return "high";
        }
        if (relativeChange.compareTo(BigDecimal.valueOf(20)) >= 0) {
            return "high";
        }
        if (relativeChange.compareTo(BigDecimal.valueOf(5)) >= 0) {
            return "medium";
        }
        return "low";
    }

    private BigDecimal relativeChange(BigDecimal delta, BigDecimal baseline) {
        if (baseline == null || baseline.compareTo(BigDecimal.ZERO) == 0) {
            return delta.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : BigDecimal.valueOf(100);
        }
        return delta.multiply(BigDecimal.valueOf(100))
                .divide(baseline, 2, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private String deltaDirection(String direction) {
        return HIGHER_IS_BETTER.equalsIgnoreCase(direction) ? "down" : "up";
    }

    private String riskTitle(MetricComparison comparison) {
        String scope = scopeLabel(comparison);
        return switch (comparison.metricCode().toLowerCase(Locale.ROOT)) {
            case "failure_count" -> "Рост числа сбоев для " + scope;
            case "p95_latency_sec" -> "Рост p95 задержки для " + scope;
            case "success_rate" -> "Снижение успешности для " + scope;
            case "reliability" -> "Снижение надежности для " + scope;
            case "scenario_coverage" -> "Снижение покрытия сценариев для " + scope;
            case "drift_score" -> "Рост риска дрифта для " + scope;
            case "hard_gate_violations" -> "Рост нарушений жестких ограничений для " + scope;
            default -> comparison.metricName() + " ухудшилась для " + scope;
        };
    }

    private String riskDescription(MetricComparison comparison, BigDecimal delta) {
        String unit = unitSuffix(comparison.unit());
        return "Текущее значение: " + comparison.currentValue() + unit
                + ", базовая линия: " + comparison.baselineValue() + unit
                + ", изменение: " + delta + unit + ".";
    }

    private String unitSuffix(String unit) {
        if (unit == null || unit.isBlank()) {
            return "";
        }
        return switch (unit) {
            case "%" -> "%";
            case "s" -> " сек";
            default -> " " + unit;
        };
    }

    private String scopeLabel(MetricComparison comparison) {
        if (comparison.agentLevel() != null && !comparison.agentLevel().isBlank()) {
            return "уровня " + comparison.agentLevel();
        }
        return comparison.scope() == null ? "системы" : comparison.scope();
    }

    private int severityRank(String severity) {
        if ("high".equalsIgnoreCase(severity)) {
            return 3;
        }
        if ("medium".equalsIgnoreCase(severity)) {
            return 2;
        }
        return 1;
    }

    public record MetricComparison(
            String metricCode,
            String metricName,
            String scope,
            String entityId,
            String agentLevel,
            BigDecimal currentValue,
            BigDecimal baselineValue,
            String direction,
            String unit,
            BigDecimal impact
    ) {
        public MetricComparison(
                String metricCode,
                String metricName,
                String scope,
                String agentLevel,
                BigDecimal currentValue,
                BigDecimal baselineValue,
                String direction,
                String unit
        ) {
            this(metricCode, metricName, scope, agentLevel, agentLevel, currentValue, baselineValue, direction, unit, null);
        }
    }

    public record RiskResult(
            List<AgentMetricsDashboardResponse.RiskDto> topRisks,
            List<AgentMetricsDashboardResponse.DegradingMetricDto> degradingMetrics
    ) {
    }

    private record Degradation(
            MetricComparison comparison,
            BigDecimal delta,
            BigDecimal relativeChange,
            BigDecimal impact,
            String severity
    ) {
    }
}
