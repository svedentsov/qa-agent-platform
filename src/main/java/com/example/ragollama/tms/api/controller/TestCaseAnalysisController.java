package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.TmsAnalysisAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * API для анализа тест-кейсов.
 * Включает: приоритет, ревью качества, умное тегирование, трассировка требований.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@RequiredArgsConstructor
@Tag(name = "Test Case Analysis", description = "API для анализа тест-кейсов")
public class TestCaseAnalysisController {

    private final TmsAnalysisAgent analysisAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== Generic Analysis ====================

    @PostMapping("/test-case-analysis/execute")
    @Operation(summary = "Анализ тест-кейса",
            description = "Универсальный анализ: приоритет, ревью качества, умное тегирование")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseAnalysis(
            @RequestBody AgentExecutionRequest request) {

        log.info("TestCaseAnalysis: testCaseId={}, mode={}",
                request.testCaseId(),
                request.input() != null ? request.input().get("mode") : "AUTO");

        AgentContext context = buildContext(request);

        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Priority Analysis ====================

    @PostMapping("/test-case-analysis/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzePriority(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "Контекст проекта") @RequestParam(required = false) String projectContext) {

        log.info("Priority analysis for testCase: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("mode", "SINGLE")
                .input("analysisType", "PriorityAnalysisSkill")
                .input("projectContext", projectContext)
                .build();

        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Review ====================

    @PostMapping("/test-case-analysis/review")
    @Operation(summary = "AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentResult>> reviewTestCase(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "Требования для проверки") @RequestParam(required = false) String requirements) {

        log.info("Review for testCase: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("requirements", requirements)
                .input("mode", "SINGLE")
                .input("analysisType", "ReviewSkill")
                .build();

        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Smart Tagging ====================

    @PostMapping("/test-case-analysis/tagging")
    @Operation(summary = "Умное тегирование тест-кейса")
    public Mono<ResponseEntity<AgentResult>> tagTestCase(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "Существующие теги") @RequestParam(required = false) List<String> existingTags) {

        log.info("Tagging for testCase: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("mode", "SINGLE")
                .input("analysisType", "SmartTaggingSkill")
                .input("existingTags", existingTags)
                .build();

        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Requirement Tracing ====================

    @PostMapping("/requirement-tracer/execute")
    @Operation(summary = "Трассировка тестов к требованиям")
    public Mono<ResponseEntity<AgentResult>> executeRequirementTracer(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing requirement-tracer for testCaseId: {}", request.testCaseId());

        AgentContext.Builder contextBuilder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "AUTO");

        if (request.input() != null && request.input().get("requirements") != null) {
            contextBuilder.input("requirements", request.input().get("requirements"));
        }

        AgentContext context = contextBuilder.build();

        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Specific Endpoints ====================

    @PostMapping("/test-cases/{id}/review")
    @Operation(summary = "Запустить AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentResult>> runReviewAgent(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forTestCase(id);
        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzeTestCasePriority(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forTestCase(id);
        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/tags")
    @Operation(summary = "Предложить умные теги")
    public Mono<ResponseEntity<AgentResult>> suggestTags(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forTestCase(id);
        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/test-cases/{id}/dependencies")
    @Operation(summary = "Анализ зависимостей тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzeDependencies(
            @PathVariable UUID id,
            @RequestBody List<UUID> relatedTestCaseIds,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forDependencyAnalysis(id, relatedTestCaseIds);
        return analysisAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Helper Methods ====================

    private AgentContext buildContext(AgentExecutionRequest request) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(builder::input);
        }

        return builder.build();
    }
}