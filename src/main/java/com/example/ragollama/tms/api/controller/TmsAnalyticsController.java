package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.api.dto.agent.requests.AgentRequests;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.TmsAnalyticsAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
@Tag(name = "TMS Project Analytics", description = "API для аналитики проекта TMS")
public class TmsAnalyticsController {

    private final TmsAnalyticsAgent analyticsAgent;
    private final AgentContextBuilder contextBuilder;
    private final AgentExecutionHistoryService historyService;

    // ==================== Generic Analytics ====================

    @PostMapping("/project-analytics/execute")
    @Operation(summary = "Аналитика проекта",
            description = "Покрытие тестами, техдолг, влияние изменений")
    public Mono<ResponseEntity<AgentResult>> executeProjectAnalytics(
            @RequestBody AgentExecutionRequest request) {

        log.info("ProjectAnalytics: projectId={}, mode={}",
                request.projectId(),
                request.input() != null ? request.input().get("analysisMode") : "SINGLE");

        AgentContext context = buildProjectContext(request);

        return analyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Coverage Analysis ====================

    @PostMapping("/project-analytics/coverage")
    @Operation(summary = "Анализ покрытия тестами")
    public Mono<ResponseEntity<AgentResult>> analyzeCoverage(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId) {

        log.info("Coverage analysis for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", "SINGLE")
                .input("analysisType", "COVERAGE")
                .build();

        return analyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Debt Analysis ====================

    @PostMapping("/project-analytics/debt")
    @Operation(summary = "Анализ тестового техдолга")
    public Mono<ResponseEntity<AgentResult>> analyzeDebt(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @Parameter(description = "Название проекта") @RequestParam(required = false) String projectName) {

        log.info("Debt analysis for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", "SINGLE")
                .input("analysisType", "DEBT")
                .input("projectName", projectName)
                .build();

        return analyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Impact Analysis ====================

    @PostMapping("/project-analytics/impact")
    @Operation(summary = "Анализ влияния изменений кода на тесты")
    public Mono<ResponseEntity<AgentResult>> analyzeImpact(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @RequestBody List<String> changedFiles) {

        log.info("Impact analysis for project: {}, {} files changed", projectId, changedFiles.size());

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("changedFiles", changedFiles)
                .input("analysisMode", "SINGLE")
                .input("analysisType", "IMPACT")
                .build();

        return analyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Dashboard ====================

    @PostMapping("/project-analytics/dashboard")
    @Operation(summary = "Полная аналитика для дашборда проекта")
    public Mono<ResponseEntity<AgentResult>> getDashboard(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @RequestBody(required = false) Map<String, Object> options) {

        log.info("Dashboard analytics for project: {}", projectId);

        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", "DASHBOARD");

        if (options != null) {
            options.forEach(builder::input);
        }

        return analyticsAgent.execute(builder.build())
                .map(ResponseEntity::ok);
    }

    // ==================== Clustering ====================

    @PostMapping("/clustering/execute")
    @Operation(summary = "Кластеризация тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeClustering(
            @RequestBody AgentRequests.ClusteringRequest request) {

        log.info("Executing clustering for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("testCaseId", request.testCaseId())
                .input("analysisType", "CLUSTERING")
                .build();

        return analyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== History ====================

    @GetMapping("/test-cases/{id}/history")
    @Operation(summary = "История запусков агентов для тест-кейса")
    public Flux<AgentExecutionHistory> getAgentHistory(@PathVariable UUID id) {
        return historyService.getTestCaseHistory(id);
    }

    // ==================== Helper Methods ====================

    private AgentContext buildProjectContext(AgentExecutionRequest request) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(builder::input);
        }

        return builder.build();
    }
}