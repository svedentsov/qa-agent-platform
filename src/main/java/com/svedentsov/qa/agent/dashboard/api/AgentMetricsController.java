package com.svedentsov.qa.agent.dashboard.api;

import com.svedentsov.qa.agent.dashboard.domain.AgentMetricsService;
import com.svedentsov.qa.agent.dashboard.domain.AlertService;
import com.svedentsov.qa.agent.dashboard.domain.AnomalyDetectionService;
import com.svedentsov.qa.agent.dashboard.model.AgentExecutionEvent;
import com.svedentsov.qa.agent.dashboard.model.AgentMetricsSummary;
import com.svedentsov.qa.agent.dashboard.model.AlertDto;
import com.svedentsov.qa.agent.dashboard.model.AlertDto.AlertListResponse;
import com.svedentsov.qa.agent.dashboard.model.AlertDto.AlertRequest;
import com.svedentsov.qa.agent.dashboard.model.AlertDto.AlertRuleDto;
import com.svedentsov.qa.agent.dashboard.model.AlertDto.AlertRuleRequest;
import com.svedentsov.qa.agent.dashboard.model.AlertDto.AlertStatus;
import com.svedentsov.qa.agent.dashboard.model.AlertDto.Severity;
import com.svedentsov.qa.agent.dashboard.model.AlertStatsResponse;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/agents")
@RequiredArgsConstructor
@Tag(name = "Agent Monitoring", description = "API for agent monitoring and analytics")
public class AgentMetricsController {

    private final AgentMetricsService metricsService;
    private final AnomalyDetectionService anomalyDetectionService;
    private final AlertService alertService;
    private final SecurityContextAccessor securityContextAccessor;

    @GetMapping("/active")
    @Operation(summary = "Get active executions")
    public List<AgentExecutionEvent> getActiveExecutions() {
        return metricsService.getActiveExecutions();
    }

    @GetMapping("/metrics/{agentId}/history")
    @Operation(summary = "Get agent metrics history")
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

    @GetMapping(value = "/events/stream", produces = "text/event-stream")
    @Operation(summary = "SSE stream for agent events")
    public Flux<ServerSentEvent<AgentExecutionEvent>> streamAgentEvents(
            @RequestParam(defaultValue = "60") int seconds) {

        return metricsService.getEventsStream(Duration.ofSeconds(seconds))
                .map(event -> ServerSentEvent.builder(event)
                        .event("agent-event")
                        .id(event.getEventId())
                        .build());
    }

    @GetMapping("/alerts")
    @Operation(summary = "Get alerts")
    public Mono<AlertListResponse> getAlerts(
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) String agentId,
            @RequestParam(defaultValue = "100") int limit) {
        return alertService.getAlerts(status, severity, agentId, limit);
    }

    @PostMapping("/alerts")
    @Operation(summary = "Create alert")
    public Mono<AlertDto> createAlert(@RequestBody AlertRequest request) {
        return alertService.createAlert(request);
    }

    @PostMapping("/alerts/{alertId}/acknowledge")
    @Operation(summary = "Acknowledge alert")
    public Mono<AlertDto> acknowledgeAlert(
            @PathVariable String alertId,
            @RequestParam(required = false) String acknowledgedBy) {
        return securityContextAccessor.resolveActor(acknowledgedBy)
                .flatMap(actor -> alertService.acknowledgeAlert(alertId, actor));
    }

    @PostMapping("/alerts/{alertId}/resolve")
    @Operation(summary = "Resolve alert")
    public Mono<AlertDto> resolveAlert(@PathVariable String alertId) {
        return alertService.resolveAlert(alertId);
    }

    @GetMapping("/alerts/stats")
    @Operation(summary = "Get alert stats")
    public Mono<AlertStatsResponse> getAlertStats() {
        return alertService.getAlertStats();
    }

    @GetMapping("/alerts/rules")
    @Operation(summary = "Get alert rules")
    public Mono<List<AlertRuleDto>> getAlertRules(
            @RequestParam(required = false) String agentId) {
        return alertService.getAlertRules(agentId);
    }

    @PostMapping("/alerts/rules")
    @Operation(summary = "Create alert rule")
    public Mono<AlertRuleDto> createAlertRule(@RequestBody AlertRuleRequest request) {
        return alertService.createAlertRule(request);
    }

    @PutMapping("/alerts/rules/{ruleId}")
    @Operation(summary = "Update alert rule")
    public Mono<AlertRuleDto> updateAlertRule(
            @PathVariable String ruleId,
            @RequestBody AlertRuleRequest request) {
        return alertService.updateAlertRule(ruleId, request);
    }

    @DeleteMapping("/alerts/rules/{ruleId}")
    @Operation(summary = "Delete alert rule")
    public Mono<Void> deleteAlertRule(@PathVariable String ruleId) {
        return alertService.deleteAlertRule(ruleId);
    }

    @PostMapping("/anomalies/check")
    @Operation(summary = "Check anomaly for metric value")
    public Mono<AnomalyDetectionService.AnomalyResult> checkAnomaly(
            @RequestParam String agentId,
            @RequestParam String metricName,
            @RequestParam double value) {
        return anomalyDetectionService.checkForAnomaly(agentId, metricName, value);
    }

    @PostMapping("/anomalies/{agentId}/reset-baseline")
    @Operation(summary = "Reset anomaly baseline")
    public Mono<Void> resetBaseline(@PathVariable String agentId) {
        anomalyDetectionService.resetBaseline(agentId);
        return Mono.empty();
    }
}
