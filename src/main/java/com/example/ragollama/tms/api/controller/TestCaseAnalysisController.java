package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.agent.api.controller.AbstractAgentController;
import com.example.ragollama.tms.agent.api.dto.AgentExecutionRequest;
import com.example.ragollama.tms.agent.application.service.AgentContextBuilder;
import com.example.ragollama.tms.agent.application.service.AgentExecutionService;
import com.example.ragollama.tms.agent.domain.model.AgentType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * API для анализа тест-кейсов.
 * Включает: приоритет, ревью качества, умное тегирование, трассировка требований.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@Tag(name = "Test Case Analysis", description = "API для анализа тест-кейсов")
public class TestCaseAnalysisController extends AbstractAgentController {

    public TestCaseAnalysisController(AgentExecutionService agentExecutionService, AgentContextBuilder contextBuilder) {
        super(agentExecutionService, contextBuilder);
    }

    // ==================== Generic Analysis ====================

    @PostMapping("/test-case-analysis/execute")
    @Operation(summary = "Анализ тест-кейса",
            description = "Универсальный анализ: приоритет, ревью качества, умное тегирование")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseAnalysis(
            @RequestBody AgentExecutionRequest request) {

        log.info("TestCaseAnalysis: testCaseId={}, mode={}",
                request.testCaseId(),
                request.input() != null ? request.input().get("mode") : "AUTO");

        AgentContext context = contextBuilder.forTestCaseAnalysis(
                request.testCaseId(),
                request.input() != null ? (String) request.input().get("mode") : null,
                request.input() != null ? (String) request.input().get("analysisType") : null,
                request.input()
        );

        return executeWithContext(AgentType.TEST_CASE_ANALYZER.getName(), context);
    }

    // ==================== Priority Analysis ====================

    @PostMapping("/test-case-analysis/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzePriority(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "Контекст проекта") @RequestParam(required = false) String projectContext) {

        log.info("Priority analysis for testCase: {}", testCaseId);

        Map<String, Object> additionalParams = projectContext != null 
                ? Map.of("projectContext", projectContext) 
                : null;

        AgentContext context = contextBuilder.forTestCaseAnalysis(testCaseId, "SINGLE", "PriorityAnalysisSkill", additionalParams);

        return executeWithContext(AgentType.TEST_CASE_ANALYZER.getName(), context);
    }

    // ==================== Review ====================

    @PostMapping("/test-case-analysis/review")
    @Operation(summary = "AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentResult>> reviewTestCase(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "Требования для проверки") @RequestParam(required = false) String requirements) {

        log.info("Review for testCase: {}", testCaseId);

        Map<String, Object> additionalParams = requirements != null 
                ? Map.of("requirements", requirements) 
                : null;

        AgentContext context = contextBuilder.forTestCaseAnalysis(testCaseId, "SINGLE", "ReviewSkill", additionalParams);

        return executeWithContext(AgentType.TEST_CASE_ANALYZER.getName(), context);
    }

    // ==================== Smart Tagging ====================

    @PostMapping("/test-case-analysis/tagging")
    @Operation(summary = "Умное тегирование тест-кейса")
    public Mono<ResponseEntity<AgentResult>> tagTestCase(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "Существующие теги") @RequestParam(required = false) List<String> existingTags) {

        log.info("Tagging for testCase: {}", testCaseId);

        Map<String, Object> additionalParams = existingTags != null 
                ? Map.of("existingTags", existingTags) 
                : null;

        AgentContext context = contextBuilder.forTestCaseAnalysis(testCaseId, "SINGLE", "SmartTaggingSkill", additionalParams);

        return executeWithContext(AgentType.TEST_CASE_ANALYZER.getName(), context);
    }

    // ==================== Requirement Tracing ====================

    @PostMapping("/requirement-tracer/execute")
    @Operation(summary = "Трассировка тестов к требованиям")
    public Mono<ResponseEntity<AgentResult>> executeRequirementTracer(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing requirement-tracer for testCaseId: {}", request.testCaseId());

        AgentContext context = contextBuilder.forWorkflowExecution(
                request.testCaseId(),
                request.projectId(),
                "AUTO",
                request.input() != null && request.input().get("requirements") != null 
                        ? Map.of("requirements", request.input().get("requirements")) 
                        : null
        );

        return executeWithContext(AgentType.TRACEABILITY.getName(), context);
    }

    // ==================== Test Case Specific Endpoints ====================

    @PostMapping("/test-cases/{id}/review")
    @Operation(summary = "Запустить AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentResult>> runReviewAgent(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return executeForTestCase(AgentType.TEST_CASE_ANALYZER.getName(), id, null);
    }

    @PostMapping("/test-cases/{id}/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzeTestCasePriority(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return executeForTestCase(AgentType.TEST_CASE_ANALYZER.getName(), id, null);
    }

    @PostMapping("/test-cases/{id}/tags")
    @Operation(summary = "Предложить умные теги")
    public Mono<ResponseEntity<AgentResult>> suggestTags(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return executeForTestCase(AgentType.TEST_CASE_ANALYZER.getName(), id, null);
    }

    @PostMapping("/test-cases/{id}/dependencies")
    @Operation(summary = "Анализ зависимостей тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzeDependencies(
            @PathVariable UUID id,
            @RequestBody List<UUID> relatedTestCaseIds,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forDependencyAnalysis(id, relatedTestCaseIds);
        return executeWithContext(AgentType.TEST_CASE_ANALYZER.getName(), context);
    }
}