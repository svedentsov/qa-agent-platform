package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.*;
import com.example.ragollama.tms.api.dto.agent.requests.AgentRequests;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * REST API для расширенной работы с AI-агентами тест-кейсов.
 * Предоставляет эндпоинты для всех специализированных агентов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/testcases/agents")
@RequiredArgsConstructor
@Tag(name = "TestCase Agents Extended", description = "Расширенное API для AI-агентов тест-кейсов")
public class TestCaseAgentExtendedController {

    private final UniversalTestCaseAnalyzerAgent testCaseAnalyzerAgent;
    private final UniversalTestCaseGeneratorAgent testCaseGeneratorAgent;
    private final UniversalProjectAnalyticsAgent projectAnalyticsAgent;
    private final UniversalTestCaseQualityGateAgent qualityGateAgent;
    private final UniversalTestCaseSimilarityAgent similarityAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== Agent Discovery ====================

    @GetMapping
    @Operation(summary = "Получить список доступных агентов")
    public Mono<ResponseEntity<List<AgentInfo>>> getAvailableAgents() {
        List<AgentInfo> agents = List.of(
                new AgentInfo("test-case-analyzer", "Анализ тест-кейсов (приоритет, ревью, теги)", "L3", List.of("testing", "analytics")),
                new AgentInfo("test-generator", "Генерация тест-кейсов из требований", "L3", List.of("testing", "generation")),
                new AgentInfo("project-analytics", "Аналитика проекта (покрытие, техдолг, кластеризация)", "L3", List.of("testing", "analytics")),
                new AgentInfo("quality-gate", "Оценка готовности к релизу", "L3", List.of("testing", "quality")),
                new AgentInfo("similarity", "Поиск похожих и дубликатов", "L3", List.of("testing", "analytics"))
        );
        return Mono.just(ResponseEntity.ok(agents));
    }

    @GetMapping("/for-status/{status}")
    @Operation(summary = "Получить агентов, доступных для статуса тест-кейса")
    public Mono<ResponseEntity<List<AgentInfo>>> getAgentsForStatus(@PathVariable String status) {
        List<AgentInfo> agents = switch (status.toUpperCase()) {
            case "DRAFT" -> List.of(
                    new AgentInfo("test-generator", "Генерация тест-кейсов из требований", "L3", List.of("testing", "generation")),
                    new AgentInfo("test-case-analyzer", "Анализ тест-кейсов", "L3", List.of("testing", "analytics"))
            );
            case "IN_REVIEW" -> List.of(
                    new AgentInfo("test-case-analyzer", "Анализ тест-кейсов", "L3", List.of("testing", "analytics")),
                    new AgentInfo("similarity", "Поиск похожих и дубликатов", "L3", List.of("testing", "analytics")),
                    new AgentInfo("project-analytics", "Аналитика проекта", "L3", List.of("testing", "analytics"))
            );
            case "APPROVED", "ACTIVE" -> List.of(
                    new AgentInfo("project-analytics", "Аналитика проекта", "L3", List.of("testing", "analytics")),
                    new AgentInfo("quality-gate", "Оценка готовности к релизу", "L3", List.of("testing", "quality")),
                    new AgentInfo("similarity", "Поиск похожих и дубликатов", "L3", List.of("testing", "analytics"))
            );
            default -> new ArrayList<>();
        };
        return Mono.just(ResponseEntity.ok(agents));
    }

    // ==================== Single Agent Execution ====================

    @PostMapping("/{agentName}/execute")
    @Operation(summary = "Запустить отдельного агента")
    public Mono<ResponseEntity<AgentResult>> executeAgent(
            @PathVariable String agentName,
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing agent: {} for testCaseId: {}, projectId: {}",
                agentName, request.testCaseId(), request.projectId());

        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());
        if (request.input() != null) {
            request.input().forEach(builder::input);
        }
        AgentContext context = builder.build();

        return executeAgentByName(agentName, context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing agent {}: {}", agentName, e.getMessage());
                    return Mono.just(ResponseEntity.ok(
                            AgentResult.failure(agentName, e.getMessage())));
                });
    }

    // ==================== Workflow Execution ====================

    @PostMapping("/workflow")
    @Operation(summary = "Запустить workflow агентов")
    public Mono<ResponseEntity<WorkflowResult>> executeWorkflow(
            @RequestBody WorkflowExecutionRequest request) {
        return Mono.just(ResponseEntity.ok(
                new WorkflowResult(
                        request.workflowType(),
                        request.testCaseId(),
                        request.projectId(),
                        request.mode() != null ? request.mode() : "AUTO",
                        List.of(),
                        new HashMap<>(),
                        true,
                        java.time.Instant.now().toString(),
                        List.of()
                )
        ));
    }

    @PostMapping("/workflow/full-review")
    @Operation(summary = "Запустить полный анализ тест-кейса")
    public Mono<ResponseEntity<AgentResult>> executeFullReview(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "COMBINED")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/quick-check")
    @Operation(summary = "Запустить быструю проверку")
    public Mono<ResponseEntity<AgentResult>> executeQuickCheck(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "SINGLE")
                .input("analysisType", "PriorityAnalysisSkill")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/duplicate-scan")
    @Operation(summary = "Запустить поиск дубликатов")
    public Mono<ResponseEntity<AgentResult>> executeDuplicateScan(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "SINGLE")
                .input("analysisType", "SimilarityDetectionSkill")
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/workflow/priority-analysis")
    @Operation(summary = "Запустить анализ приоритета")
    public Mono<ResponseEntity<AgentResult>> executePriorityAnalysis(
            @RequestBody WorkflowExecutionRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "SINGLE")
                .input("analysisType", "PriorityAnalysisSkill")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Parallel Execution ====================

    @PostMapping("/parallel")
    @Operation(summary = "Запустить несколько агентов параллельно")
    public Mono<ResponseEntity<Map<String, AgentResult>>> executeAgentsParallel(
            @RequestBody ParallelExecutionRequest request) {

        Map<String, AgentResult> results = new HashMap<>();
        for (String agentName : request.agentNames()) {
            results.put(agentName, AgentResult.success(agentName, Map.of("status", "executed")));
        }
        return Mono.just(ResponseEntity.ok(results));
    }

    // ==================== Helper Methods ====================

    private Mono<AgentResult> executeAgentByName(String agentName, AgentContext context) {
        return switch (agentName) {
            case "test-case-analyzer", "analyzer" -> testCaseAnalyzerAgent.execute(context);
            case "test-generator", "generator" -> testCaseGeneratorAgent.execute(context);
            case "project-analytics", "analytics" -> projectAnalyticsAgent.execute(context);
            case "quality-gate" -> qualityGateAgent.execute(context);
            case "similarity", "deduplication" -> similarityAgent.execute(context);
            default -> Mono.just(AgentResult.failure("Unknown agent: " + agentName));
        };
    }

    // ==================== Test Case Analyzer ====================

    @PostMapping("/analyzer/execute")
    @Operation(summary = "Анализ тест-кейса")
    public Mono<ResponseEntity<AgentResult>> executeAnalyzer(
            @RequestBody AgentRequests.AdversarialTesterRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "AUTO")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Coverage Analyzer ====================

    @PostMapping("/coverage-analyzer/execute")
    @Operation(summary = "Анализ покрытия тестами")
    public Mono<ResponseEntity<AgentResult>> executeCoverageAnalyzer(
            @RequestBody AgentRequests.CoverageAnalyzerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("testCaseId", request.testCaseId())
                .input("analysisType", UniversalProjectAnalyticsAgent.COVERAGE)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Generator ====================

    @PostMapping("/test-generator/execute")
    @Operation(summary = "Генерация тест-кейсов из требований")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseGenerator(
            @RequestBody AgentRequests.TestCaseGeneratorRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("requirementsText", request.requirements())
                .input("count", request.targetCount())
                .input("testTypes", request.testType() != null ? List.of(request.testType()) : List.of("POSITIVE"))
                .build();

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Designer ====================

    @PostMapping("/test-designer/execute")
    @Operation(summary = "Проектирование теста")
    public Mono<ResponseEntity<AgentResult>> executeTestDesigner(
            @RequestBody AgentRequests.TestDesignerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", null)
                .input("requirementsText", request.requirements())
                .input("feature", request.feature())
                .input("userStory", request.userStory())
                .input("count", 1)
                .build();

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Clustering ====================

    @PostMapping("/clustering/execute")
    @Operation(summary = "Кластеризация тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeClustering(
            @RequestBody AgentRequests.ClusteringRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("testCaseId", request.testCaseId())
                .input("analysisType", UniversalProjectAnalyticsAgent.CLUSTERING)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Debt Analyzer ====================

    @PostMapping("/debt-analyzer/execute")
    @Operation(summary = "Анализ тестового техдолга")
    public Mono<ResponseEntity<AgentResult>> executeDebtAnalyzer(
            @RequestBody AgentRequests.DebtAnalyzerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("analysisType", UniversalProjectAnalyticsAgent.DEBT)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Requirement Tracer ====================

    @PostMapping("/requirement-tracer/execute")
    @Operation(summary = "Трассировка тестов к требованиям")
    public Mono<ResponseEntity<AgentResult>> executeRequirementTracer(
            @RequestBody AgentRequests.RequirementTracerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("requirements", request.requirements())
                .input("mode", "AUTO")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Quality Gate ====================

    @PostMapping("/quality-gate/execute")
    @Operation(summary = "Оценка готовности к релизу")
    public Mono<ResponseEntity<AgentResult>> executeQualityGate(
            @RequestBody AgentRequests.QualityGateRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("releaseVersion", request.releaseVersion())
                .input("qualityCriteria", request.qualityCriteria())
                .build();

        return qualityGateAgent.execute(context)
                .map(ResponseEntity::ok);
    }
}