package com.example.ragollama.tms.api.controller;

import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentMetricsCollector;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentMetricsCollector.EnricherHealthIssue;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentMetricsCollector.EnricherStatistics;
import com.example.ragollama.tms.application.service.agents.support.prompt.EnrichmentMetricsCollector.OverallStatistics;
import com.example.ragollama.tms.application.service.agents.support.prompt.PromptEnrichmentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST API для мониторинга метрик обогащения промптов.
 * <p>
 * Endpoints:
 * - GET /api/enrichment/metrics/overall - общая статистика
 * - GET /api/enrichment/metrics/enrichers - статистика по всем обогатителям
 * - GET /api/enrichment/metrics/enrichers/{name} - статистика по конкретному обогатителю
 * - GET /api/enrichment/metrics/issues - проблемы с обогатителями
 * - GET /api/enrichment/metrics/top - топ обогатителей по качеству
 * - DELETE /api/enrichment/metrics - очистка метрик
 */
@RestController
@RequestMapping("/api/enrichment/metrics")
@RequiredArgsConstructor
public class EnrichmentMetricsController {

    private final PromptEnrichmentService enrichmentService;

    /**
     * Возвращает общую статистику по всем обогатителям.
     */
    @GetMapping("/overall")
    public ResponseEntity<OverallStatistics> getOverallStatistics() {
        return ResponseEntity.ok(enrichmentService.getOverallStatistics());
    }

    /**
     * Возвращает статистику по всем обогатителям.
     */
    @GetMapping("/enrichers")
    public ResponseEntity<Map<String, EnricherStatistics>> getAllEnricherStatistics() {
        return ResponseEntity.ok(enrichmentService.getEnricherStatistics());
    }

    /**
     * Возвращает статистику по конкретному обогатителю.
     */
    @GetMapping("/enrichers/{name}")
    public ResponseEntity<EnricherStatistics> getEnricherStatistics(@PathVariable String name) {
        EnricherStatistics stats = enrichmentService.getMetricsCollector().getStatistics(name);
        if (stats == null || stats.getTotalExecutions() == 0) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(stats);
    }

    /**
     * Возвращает список обогатителей с проблемами.
     */
    @GetMapping("/issues")
    public ResponseEntity<List<EnricherHealthIssue>> getEnrichersWithIssues() {
        return ResponseEntity.ok(enrichmentService.getEnrichersWithIssues());
    }

    /**
     * Возвращает топ обогатителей по качеству.
     */
    @GetMapping("/top")
    public ResponseEntity<List<Map.Entry<String, Double>>> getTopEnrichers(
            @RequestParam(defaultValue = "5") int limit) {
        return ResponseEntity.ok(enrichmentService.getMetricsCollector().getTopEnrichersByQuality(limit));
    }

    /**
     * Очищает все метрики.
     */
    @DeleteMapping
    public ResponseEntity<Void> clearMetrics() {
        enrichmentService.getMetricsCollector().clear();
        return ResponseEntity.noContent().build();
    }

    /**
     * Возвращает сводку о состоянии обогащения.
     */
    @GetMapping("/summary")
    public ResponseEntity<EnrichmentSummary> getSummary() {
        OverallStatistics overall = enrichmentService.getOverallStatistics();
        List<EnricherHealthIssue> issues = enrichmentService.getEnrichersWithIssues();
        
        String healthStatus;
        if (overall.getTotalExecutions() == 0) {
            healthStatus = "NO_DATA";
        } else if (overall.getSuccessRate() >= 95 && overall.getAverageQualityScore() >= 70) {
            healthStatus = "HEALTHY";
        } else if (overall.getSuccessRate() >= 90 && overall.getAverageQualityScore() >= 50) {
            healthStatus = "DEGRADED";
        } else {
            healthStatus = "UNHEALTHY";
        }

        return ResponseEntity.ok(EnrichmentSummary.builder()
                .healthStatus(healthStatus)
                .totalExecutions(overall.getTotalExecutions())
                .successRate(overall.getSuccessRate())
                .averageQualityScore(overall.getAverageQualityScore())
                .averageExecutionTimeMs(overall.getAverageExecutionTimeMs())
                .enricherCount(overall.getEnricherCount())
                .issuesCount(issues.size())
                .build());
    }

    /**
     * Сводка о состоянии обогащения.
     */
    @lombok.Builder
    @lombok.Data
    public static class EnrichmentSummary {
        private String healthStatus;
        private long totalExecutions;
        private double successRate;
        private double averageQualityScore;
        private double averageExecutionTimeMs;
        private int enricherCount;
        private int issuesCount;
    }
}