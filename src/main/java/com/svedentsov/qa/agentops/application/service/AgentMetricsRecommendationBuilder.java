package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.AgentMetricsDashboardResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
public class AgentMetricsRecommendationBuilder {

    public List<AgentMetricsDashboardResponse.RecommendedActionDto> build(
            List<AgentMetricsDashboardResponse.RiskDto> risks,
            List<AgentMetricsDashboardResponse.DegradingMetricDto> degradingMetrics
    ) {
        if ((risks == null || risks.isEmpty()) && (degradingMetrics == null || degradingMetrics.isEmpty())) {
            return List.of();
        }

        List<AgentMetricsDashboardResponse.RecommendedActionDto> actions = new ArrayList<>();
        Set<String> emitted = new HashSet<>();

        if (risks != null) {
            risks.forEach(risk -> addActionForRisk(actions, emitted, risk));
        }
        if (degradingMetrics != null) {
            degradingMetrics.forEach(metric -> addActionForMetric(actions, emitted, metric));
        }

        return actions.stream()
                .limit(5)
                .toList();
    }

    private void addActionForRisk(
            List<AgentMetricsDashboardResponse.RecommendedActionDto> actions,
            Set<String> emitted,
            AgentMetricsDashboardResponse.RiskDto risk
    ) {
        if (risk == null || risk.metricCode() == null) {
            return;
        }
        addAction(actions, emitted, actionFor(
                risk.metricCode(),
                risk.agentLevel(),
                null,
                risk.severity(),
                risk.title()
        ));
    }

    private void addActionForMetric(
            List<AgentMetricsDashboardResponse.RecommendedActionDto> actions,
            Set<String> emitted,
            AgentMetricsDashboardResponse.DegradingMetricDto metric
    ) {
        if (metric == null || metric.metricCode() == null) {
            return;
        }
        addAction(actions, emitted, actionFor(
                metric.metricCode(),
                metric.agentLevel(),
                null,
                metric.severity(),
                metric.metricName()
        ));
    }

    private AgentMetricsDashboardResponse.RecommendedActionDto actionFor(
            String metricCode,
            String agentLevel,
            String agentName,
            String severity,
            String sourceRiskTitle
    ) {
        String normalizedCode = metricCode.toLowerCase(Locale.ROOT);
        String priority = "high".equalsIgnoreCase(severity) ? "high" : "medium";
        return switch (normalizedCode) {
            case "failure_count", "reliability" -> AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                    .code("investigate_runtime_reliability")
                    .title("Проверить надежность запусков")
                    .description("Разберите неуспешные выполнения, валидацию инструментов, повторные попытки и защитные правила промптов для затронутых агентов.")
                    .priority(priority)
                    .agentLevel(agentLevel)
                    .agentName(agentName)
                    .metricCode(metricCode)
                    .sourceRiskTitle(sourceRiskTitle)
                    .build();
            case "p95_latency_sec" -> AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                    .code("analyze_slow_paths")
                    .title("Разобрать медленные маршруты оркестрации")
                    .description("Проверьте самые медленные запуски и сократите блокирующие вызовы, повторные попытки или задержки модели и инструментов для затронутого уровня.")
                    .priority(priority)
                    .agentLevel(agentLevel)
                    .agentName(agentName)
                    .metricCode(metricCode)
                    .sourceRiskTitle(sourceRiskTitle)
                    .build();
            case "scenario_coverage" -> AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                    .code("expand_evaluation_scenarios")
                    .title("Расширить сценарии оценки")
                    .description("Добавьте недостающие сценарии L3-L4 и повторно рассчитайте карточки оценки, чтобы закрыть пробелы покрытия.")
                    .priority(priority)
                    .agentLevel(agentLevel)
                    .agentName(agentName)
                    .metricCode(metricCode)
                    .sourceRiskTitle(sourceRiskTitle)
                    .build();
            case "drift_score" -> AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                    .code("review_drift_baseline")
                    .title("Проверить базовую линию дрифта")
                    .description("Повторно проверьте изменения промпта или модели и обновляйте базовые линии только после валидации нового поведения.")
                    .priority(priority)
                    .agentLevel(agentLevel)
                    .agentName(agentName)
                    .metricCode(metricCode)
                    .sourceRiskTitle(sourceRiskTitle)
                    .build();
            case "hard_gate_violations" -> AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                    .code("resolve_hard_gate_violations")
                    .title("Сначала устранить нарушения жестких ограничений")
                    .description("Начните с агентов и метрик, не прошедших жесткие ограничения, прежде чем оптимизировать менее приоритетные метрики.")
                    .priority("high")
                    .agentLevel(agentLevel)
                    .agentName(agentName)
                    .metricCode(metricCode)
                    .sourceRiskTitle(sourceRiskTitle)
                    .build();
            default -> AgentMetricsDashboardResponse.RecommendedActionDto.builder()
                    .code("review_degrading_metric")
                    .title("Проверить деградирующую метрику")
                    .description("Разберите регрессию метрики и проверьте свежие входные данные карточки оценки для затронутой области.")
                    .priority(priority)
                    .agentLevel(agentLevel)
                    .agentName(agentName)
                    .metricCode(metricCode)
                    .sourceRiskTitle(sourceRiskTitle)
                    .build();
        };
    }

    private void addAction(
            List<AgentMetricsDashboardResponse.RecommendedActionDto> actions,
            Set<String> emitted,
            AgentMetricsDashboardResponse.RecommendedActionDto action
    ) {
        String key = action.code() + "|" + action.agentLevel() + "|" + action.metricCode();
        if (emitted.add(key)) {
            actions.add(action);
        }
    }
}
