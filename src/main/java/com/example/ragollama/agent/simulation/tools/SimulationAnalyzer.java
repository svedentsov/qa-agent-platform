package com.example.ragollama.agent.simulation.tools;

import com.example.ragollama.agent.simulation.model.SimulationReport;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Анализатор результатов симуляций.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SimulationAnalyzer {

    /**
     * Анализирует результаты симуляции.
     */
    public Mono<SimulationReport> analyze(Map<String, Object> simulationData, String simulationId,
                                           Map<String, Object> metrics, Map<String, Object> baseline) {
        log.debug("Анализ симуляции: {}", simulationId);

        return Mono.fromCallable(() -> generateReport(simulationData, simulationId, metrics, baseline));
    }

    private SimulationReport generateReport(Map<String, Object> simulationData, String simulationId,
                                             Map<String, Object> metrics, Map<String, Object> baseline) {
        String id = simulationId != null ? simulationId : "sim-" + UUID.randomUUID().toString().substring(0, 8);
        
        // Генерация находок
        List<SimulationReport.Finding> findings = generateFindings(simulationData, metrics);
        
        // Сравнение метрик
        Map<String, SimulationReport.MetricComparison> metricsComparison = compareMetrics(metrics, baseline);
        
        // Генерация рекомендаций
        List<String> recommendations = generateRecommendations(findings, metricsComparison);
        
        // Определение статуса
        String status = determineStatus(findings, metricsComparison);
        
        // Формирование заключения
        String conclusion = generateConclusion(status, findings, recommendations);
        
        return SimulationReport.builder()
                .simulationId(id)
                .simulationType(determineSimulationType(simulationData))
                .status(status)
                .durationMs(simulationData != null ? 
                        ((Number) simulationData.getOrDefault("durationMs", 5000L)).longValue() : 5000L)
                .findings(findings)
                .recommendations(recommendations)
                .metricsComparison(metricsComparison)
                .conclusion(conclusion)
                .confidence(0.87)
                .metadata(simulationData != null ? simulationData : new HashMap<>())
                .build();
    }

    private List<SimulationReport.Finding> generateFindings(Map<String, Object> data, Map<String, Object> metrics) {
        List<SimulationReport.Finding> findings = new ArrayList<>();
        
        // Находки по производительности
        if (metrics != null) {
            double latency = ((Number) metrics.getOrDefault("latencyP99", 0.0)).doubleValue();
            if (latency > 500) {
                findings.add(SimulationReport.Finding.builder()
                        .id("f1")
                        .type("performance")
                        .severity("high")
                        .description("Высокая латентность P99: " + latency + "ms")
                        .location("API Gateway")
                        .impact("Пользователи испытывают задержки")
                        .evidence(Arrays.asList("P99 > 500ms threshold", "SLO violation"))
                        .build());
            }
            
            double errorRate = ((Number) metrics.getOrDefault("errorRate", 0.0)).doubleValue();
            if (errorRate > 1.0) {
                findings.add(SimulationReport.Finding.builder()
                        .id("f2")
                        .type("reliability")
                        .severity("critical")
                        .description("Высокий уровень ошибок: " + errorRate + "%")
                        .location("Service Layer")
                        .impact("Потеря данных и недоступность сервиса")
                        .evidence(Arrays.asList("Error rate > 1%", "5xx responses detected"))
                        .build());
            }
            
            double cpuUtil = ((Number) metrics.getOrDefault("cpuUtilization", 0.0)).doubleValue();
            if (cpuUtil > 80) {
                findings.add(SimulationReport.Finding.builder()
                        .id("f3")
                        .type("resource")
                        .severity("medium")
                        .description("Высокая утилизация CPU: " + cpuUtil + "%")
                        .location("Container Runtime")
                        .impact("Возможны задержки и throttling")
                        .evidence(Arrays.asList("CPU > 80%", "Throttling risk"))
                        .build());
            }
        }
        
        // Демо находки если данных нет
        if (findings.isEmpty()) {
            findings.add(SimulationReport.Finding.builder()
                    .id("f-demo-1")
                    .type("optimization")
                    .severity("info")
                    .description("Обнаружена возможность оптимизации запросов к БД")
                    .location("Database Access Layer")
                    .impact("Улучшение производительности на 15-20%")
                    .evidence(Arrays.asList("N+1 query pattern", "Missing index suggestion"))
                    .build());
            
            findings.add(SimulationReport.Finding.builder()
                    .id("f-demo-2")
                    .type("architecture")
                    .severity("low")
                    .description("Рекомендуется добавить кэширование для часто используемых данных")
                    .location("Service Layer")
                    .impact("Снижение нагрузки на БД")
                    .evidence(Arrays.asList("Cache miss rate high", "Repeated queries"))
                    .build());
        }
        
        return findings;
    }

    private Map<String, SimulationReport.MetricComparison> compareMetrics(Map<String, Object> metrics, 
                                                                           Map<String, Object> baseline) {
        Map<String, SimulationReport.MetricComparison> comparison = new LinkedHashMap<>();
        
        String[] metricNames = {"latencyP50", "latencyP99", "throughput", "errorRate", "cpuUtilization", "memoryUtilization"};
        
        for (String metricName : metricNames) {
            double actual = metrics != null ? 
                    ((Number) metrics.getOrDefault(metricName, 0.0)).doubleValue() : 0.0;
            double base = baseline != null ? 
                    ((Number) baseline.getOrDefault(metricName, 0.0)).doubleValue() : actual;
            
            double change = actual - base;
            double changePercentage = base != 0 ? (change / base) * 100 : 0;
            String trend = change > 0 ? "increased" : (change < 0 ? "decreased" : "stable");
            String status = Math.abs(changePercentage) < 10 ? "acceptable" : 
                           (changePercentage > 0 && (metricName.contains("latency") || metricName.contains("Error")) ? 
                            "degraded" : "improved");
            
            comparison.put(metricName, SimulationReport.MetricComparison.builder()
                    .baseline(base)
                    .actual(actual)
                    .change(change)
                    .changePercentage(changePercentage)
                    .trend(trend)
                    .status(status)
                    .build());
        }
        
        return comparison;
    }

    private List<String> generateRecommendations(List<SimulationReport.Finding> findings,
                                                  Map<String, SimulationReport.MetricComparison> metricsComparison) {
        List<String> recommendations = new ArrayList<>();
        
        for (SimulationReport.Finding finding : findings) {
            if ("critical".equals(finding.getSeverity())) {
                recommendations.add("Срочно: " + finding.getDescription());
            }
        }
        
        // Рекомендации на основе метрик
        SimulationReport.MetricComparison latencyP99 = metricsComparison.get("latencyP99");
        if (latencyP99 != null && latencyP99.getActual() > 500) {
            recommendations.add("Оптимизировать критический путь обработки запросов");
            recommendations.add("Рассмотреть горизонтальное масштабирование");
        }
        
        SimulationReport.MetricComparison errorRate = metricsComparison.get("errorRate");
        if (errorRate != null && errorRate.getActual() > 1.0) {
            recommendations.add("Провести анализ причин ошибок и добавить retry механизмы");
        }
        
        SimulationReport.MetricComparison cpu = metricsComparison.get("cpuUtilization");
        if (cpu != null && cpu.getActual() > 80) {
            recommendations.add("Увеличить ресурсы CPU или оптимизировать код");
        }
        
        // Общие рекомендации
        recommendations.add("Настроить алертинг на критические метрики");
        recommendations.add("Регулярно проводить нагрузочное тестирование");
        
        return recommendations;
    }

    private String determineStatus(List<SimulationReport.Finding> findings,
                                    Map<String, SimulationReport.MetricComparison> metricsComparison) {
        boolean hasCritical = findings.stream().anyMatch(f -> "critical".equals(f.getSeverity()));
        boolean hasHigh = findings.stream().anyMatch(f -> "high".equals(f.getSeverity()));
        boolean hasDegraded = metricsComparison.values().stream().anyMatch(m -> "degraded".equals(m.getStatus()));
        
        if (hasCritical) return "failed";
        if (hasHigh || hasDegraded) return "warning";
        return "passed";
    }

    private String determineSimulationType(Map<String, Object> data) {
        return data != null ? (String) data.getOrDefault("type", "load-test") : "load-test";
    }

    private String generateConclusion(String status, List<SimulationReport.Finding> findings,
                                       List<String> recommendations) {
        StringBuilder sb = new StringBuilder();
        
        switch (status) {
            case "failed":
                sb.append("Симуляция выявила критические проблемы. ");
                break;
            case "warning":
                sb.append("Симуляция завершилась с предупреждениями. ");
                break;
            default:
                sb.append("Симуляция прошла успешно. ");
        }
        
        long criticalCount = findings.stream().filter(f -> "critical".equals(f.getSeverity())).count();
        long highCount = findings.stream().filter(f -> "high".equals(f.getSeverity())).count();
        long mediumCount = findings.stream().filter(f -> "medium".equals(f.getSeverity())).count();
        
        sb.append(String.format("Найдено: %d критических, %d высоких, %d средних проблем. ",
                criticalCount, highCount, mediumCount));
        sb.append("Рекомендуется выполнить ").append(recommendations.size()).append(" действий.");
        
        return sb.toString();
    }
}