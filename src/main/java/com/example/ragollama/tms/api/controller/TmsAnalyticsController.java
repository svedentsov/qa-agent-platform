package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.tms.agent.api.controller.AbstractAgentController;
import com.example.ragollama.tms.agent.api.dto.AgentExecutionRequest;
import com.example.ragollama.tms.agent.api.dto.requests.AgentRequests;
import com.example.ragollama.tms.agent.application.service.AgentContextBuilder;
import com.example.ragollama.tms.agent.application.service.AgentExecutionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * API для аналитики проекта.
 * Включает: покрытие тестами, техдолг, влияние изменений, кластеризация, дашборд.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@Tag(name = "TMS Project Analytics", description = "API для аналитики проекта TMS")
public class TmsAnalyticsController extends AbstractAgentController {

    private static final String ANALYTICS_AGENT = "project-statistics";

    private final AgentExecutionHistoryService historyService;

    public TmsAnalyticsController(AgentExecutionService agentExecutionService,
                                   AgentContextBuilder contextBuilder,
                                   AgentExecutionHistoryService historyService) {
        super(agentExecutionService, contextBuilder);
        this.historyService = historyService;
    }

    // ==================== Generic Analytics ====================

    @PostMapping("/project-analytics/execute")
    @Operation(summary = "Аналитика проекта",
            description = "Покрытие тестами, техдолг, влияние изменений")
    public Mono<ResponseEntity<AgentResult>> executeProjectAnalytics(
            @RequestBody AgentExecutionRequest request) {

        log.info("ProjectAnalytics: projectId={}, mode={}",
                request.projectId(),
                request.input() != null ? request.input().get("analysisMode") : "SINGLE");

        AgentContext context = contextBuilder.forProjectAnalytics(
                request.projectId(),
                request.input() != null ? (String) request.input().get("analysisMode") : null,
                request.input() != null ? (String) request.input().get("analysisType") : null,
                request.input()
        );

        return executeWithContext(ANALYTICS_AGENT, context);
    }

    // ==================== Coverage Analysis ====================

    @PostMapping("/project-analytics/coverage")
    @Operation(summary = "Анализ покрытия тестами")
    public Mono<ResponseEntity<AgentResult>> analyzeCoverage(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId) {

        log.info("Coverage analysis for project: {}", projectId);

        AgentContext context = contextBuilder.forProjectAnalytics(projectId, "SINGLE", "COVERAGE");

        return executeWithContext(ANALYTICS_AGENT, context);
    }

    // ==================== Debt Analysis ====================

    @PostMapping("/project-analytics/debt")
    @Operation(summary = "Анализ тестового техдолга")
    public Mono<ResponseEntity<AgentResult>> analyzeDebt(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @Parameter(description = "Название проекта") @RequestParam(required = false) String projectName) {

        log.info("Debt analysis for project: {}", projectId);

        Map<String, Object> additionalParams = projectName != null 
                ? Map.of("projectName", projectName) 
                : null;
        
        AgentContext context = contextBuilder.forProjectAnalytics(projectId, "SINGLE", "DEBT", additionalParams);

        return executeWithContext(ANALYTICS_AGENT, context);
    }

    // ==================== Impact Analysis ====================

    @PostMapping("/project-analytics/impact")
    @Operation(summary = "Анализ влияния изменений кода на тесты")
    public Mono<ResponseEntity<AgentResult>> analyzeImpact(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @RequestBody List<String> changedFiles) {

        log.info("Impact analysis for project: {}, {} files changed", projectId, changedFiles.size());

        AgentContext context = contextBuilder.forImpactAnalysis(projectId, changedFiles);

        return executeWithContext(ANALYTICS_AGENT, context);
    }

    // ==================== Dashboard ====================

    @PostMapping("/project-analytics/dashboard")
    @Operation(summary = "Полная аналитика для дашборда проекта")
    public Mono<ResponseEntity<AgentResult>> getDashboard(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @RequestBody(required = false) Map<String, Object> options) {

        log.info("Dashboard analytics for project: {}", projectId);

        AgentContext context = contextBuilder.forProjectAnalytics(projectId, "DASHBOARD", null, options);

        return executeWithContext(ANALYTICS_AGENT, context);
    }

    // ==================== Clustering ====================

    @PostMapping("/clustering/execute")
    @Operation(summary = "Кластеризация тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeClustering(
            @RequestBody AgentRequests.ClusteringRequest request) {

        log.info("Executing clustering for projectId: {}", request.projectId());

        AgentContext context = contextBuilder.forProjectAnalytics(
                request.projectId(),
                null,
                "CLUSTERING",
                request.testCaseId() != null ? Map.of("testCaseId", request.testCaseId()) : null
        );

        return executeWithContext(ANALYTICS_AGENT, context);
    }

    // ==================== History ====================

    @GetMapping("/test-cases/{id}/history")
    @Operation(summary = "История запусков агентов для тест-кейса")
    public Flux<AgentExecutionHistory> getAgentHistory(@PathVariable UUID id) {
        return historyService.getTestCaseHistory(id);
    }
}