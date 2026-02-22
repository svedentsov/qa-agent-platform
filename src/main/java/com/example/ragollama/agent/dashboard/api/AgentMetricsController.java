package com.example.ragollama.agent.dashboard.api;

import com.example.ragollama.agent.dashboard.domain.AgentMetricsService;
import com.example.ragollama.agent.dashboard.domain.AnomalyDetectionService;
import com.example.ragollama.agent.dashboard.model.AgentExecutionEvent;
import com.example.ragollama.agent.dashboard.model.AgentMetricsSummary;
import com.example.ragollama.agent.dashboard.model.CostMetricsDto;
import com.example.ragollama.agent.dashboard.model.AlertDto;
import com.example.ragollama.agent.dashboard.model.AlertDto.AlertListResponse;
import com.example.ragollama.agent.dashboard.model.AlertDto.AlertRequest;
import com.example.ragollama.agent.dashboard.model.AlertDto.AlertRuleRequest;
import com.example.ragollama.agent.dashboard.model.AlertDto.AlertRuleDto;
import com.example.ragollama.agent.dashboard.model.AlertDto.AlertStatus;
import com.example.ragollama.agent.dashboard.model.AlertDto.Severity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * REST контроллер для мониторинга метрик агентов.
 */
@RestController
@RequestMapping("/api/v1/agents")
@RequiredArgsConstructor
@Tag(name = "Agent Monitoring", description = "API для мониторинга и аналитики агентов")
public class AgentMetricsController {

    private final AgentMetricsService metricsService;
    private final AnomalyDetectionService anomalyDetectionService;
    private final com.example.ragollama.agent.dashboard.domain.AlertService alertService;

    // ==================== Metrics API ====================

    @GetMapping("/metrics/summary")
    @Operation(summary = "Получить сводку метрик агентов",
            description = "Возвращает агрегированные метрики всех агентов за указанный период")
    public Mono<AgentMetricsSummary> getMetricsSummary(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end,
            @RequestParam(defaultValue = "daily") String granularity) {
        return metricsService.getMetricsSummary(start, end, granularity);
    }

    @GetMapping("/metrics/costs")
    @Operation(summary = "Получить метрики стоимости",
            description = "Возвращает метрики стоимости использования агентов")
    public Mono<CostMetricsDto> getCostMetrics(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end) {
        return metricsService.getCostMetrics(start, end);
    }

    @GetMapping("/active")
    @Operation(summary = "Получить активные выполнения",
            description = "Возвращает список активных выполнений агентов")
    public List<AgentExecutionEvent> getActiveExecutions() {
        return metricsService.getActiveExecutions();
    }

    @GetMapping("/metrics/{agentId}/history")
    @Operation(summary = "Получить историю метрик агента",
            description = "Возвращает историю метрик для конкретного агента")
    public Mono<AgentMetricsSummary.AgentMetricItem> getAgentMetricsHistory(
            @PathVariable String agentId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant start,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant end) {
        
        return metricsService.getMetricsSummary(start, end, "daily")
                .map(summary -> summary.getAgentMetrics().stream()
                        .filter(m -> agentId.equals(m.getAgentId()))
                        .findFirst()
                        .orElse(null));
    }

    // ==================== SSE / Real-time ====================

    @GetMapping(value = "/events/stream", produces = "text/event-stream")
    @Operation(summary = "SSE поток событий агентов",
            description = "Server-Sent Events поток для real-time обновлений статуса агентов")
    public Flux<ServerSentEvent<AgentExecutionEvent>> streamAgentEvents(
            @RequestParam(defaultValue = "60") int seconds) {
        
        return metricsService.getEventsStream(Duration.ofSeconds(seconds))
                .map(event -> ServerSentEvent.builder(event)
                        .event("agent-event")
                        .id(event.getEventId())
                        .build());
    }

    // ==================== Alerts API ====================

    @GetMapping("/alerts")
    @Operation(summary = "Получить список алертов",
            description = "Возвращает список алертов с возможностью фильтрации")
    public Mono<AlertListResponse> getAlerts(
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) String agentId,
            @RequestParam(defaultValue = "100") int limit) {
        return alertService.getAlerts(status, severity, agentId, limit);
    }

    @PostMapping("/alerts")
    @Operation(summary = "Создать алерт",
            description = "Создает новый алерт для агента")
    public Mono<AlertDto> createAlert(@RequestBody AlertRequest request) {
        return alertService.createAlert(request);
    }

    @PostMapping("/alerts/{alertId}/acknowledge")
    @Operation(summary = "Подтвердить алерт",
            description = "Подтверждает получение алерта")
    public Mono<AlertDto> acknowledgeAlert(
            @PathVariable String alertId,
            @RequestParam(defaultValue = "system") String acknowledgedBy) {
        return alertService.acknowledgeAlert(alertId, acknowledgedBy);
    }

    @PostMapping("/alerts/{alertId}/resolve")
    @Operation(summary = "Разрешить алерт",
            description = "Отмечает алерт как разрешенный")
    public Mono<AlertDto> resolveAlert(@PathVariable String alertId) {
        return alertService.resolveAlert(alertId);
    }

    @GetMapping("/alerts/stats")
    @Operation(summary = "Получить статистику алертов",
            description = "Возвращает статистику по алертам")
    public Mono<Map<String, Object>> getAlertStats() {
        return alertService.getAlertStats();
    }

    // ==================== Alert Rules API ====================

    @GetMapping("/alerts/rules")
    @Operation(summary = "Получить список правил алертов")
    public Mono<List<AlertRuleDto>> getAlertRules(
            @RequestParam(required = false) String agentId) {
        return alertService.getAlertRules(agentId);
    }

    @PostMapping("/alerts/rules")
    @Operation(summary = "Создать правило алерта")
    public Mono<AlertRuleDto> createAlertRule(@RequestBody AlertRuleRequest request) {
        return alertService.createAlertRule(request);
    }

    @PutMapping("/alerts/rules/{ruleId}")
    @Operation(summary = "Обновить правило алерта")
    public Mono<AlertRuleDto> updateAlertRule(
            @PathVariable String ruleId,
            @RequestBody AlertRuleRequest request) {
        return alertService.updateAlertRule(ruleId, request);
    }

    @DeleteMapping("/alerts/rules/{ruleId}")
    @Operation(summary = "Удалить правило алерта")
    public Mono<Void> deleteAlertRule(@PathVariable String ruleId) {
        return alertService.deleteAlertRule(ruleId);
    }

    // ==================== Anomaly Detection API ====================

    @GetMapping("/anomalies")
    @Operation(summary = "Получить обнаруженные аномалии",
            description = "Возвращает список обнаруженных аномалий")
    public Mono<List<AnomalyDetectionService.AnomalyResult>> getAnomalies(
            @RequestParam(required = false) String agentId) {
        
        List<AgentExecutionEvent> events = metricsService.getActiveExecutions();
        return anomalyDetectionService.checkAllAgentsForAnomalies(events)
                .map(results -> agentId == null ? results : 
                        results.stream()
                                .filter(a -> agentId.equals(a.getAgentId()))
                                .toList());
    }

    @PostMapping("/anomalies/check")
    @Operation(summary = "Проверить метрику на аномалию",
            description = "Проверяет конкретную метрику на аномалию")
    public Mono<AnomalyDetectionService.AnomalyResult> checkAnomaly(
            @RequestParam String agentId,
            @RequestParam String metricName,
            @RequestParam double value) {
        return anomalyDetectionService.checkForAnomaly(agentId, metricName, value);
    }

    @PostMapping("/anomalies/{agentId}/reset-baseline")
    @Operation(summary = "Сбросить baseline для агента",
            description = "Сбрасывает статистику baseline для указанного агента")
    public Mono<Void> resetBaseline(@PathVariable String agentId) {
        anomalyDetectionService.resetBaseline(agentId);
        return Mono.empty();
    }
}
