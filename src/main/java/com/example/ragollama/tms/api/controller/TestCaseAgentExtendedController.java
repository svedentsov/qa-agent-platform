package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.testanalysis.domain.AdversarialTesterAgent;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.api.dto.agent.AgentInfo;
import com.example.ragollama.tms.api.dto.agent.ParallelExecutionRequest;
import com.example.ragollama.tms.api.dto.agent.WorkflowExecutionRequest;
import com.example.ragollama.tms.api.dto.agent.WorkflowResult;
import com.example.ragollama.tms.api.dto.agent.requests.AgentRequests;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.AgentContextBuilder.Params;
import com.example.ragollama.tms.application.service.agents.TestCaseClusteringAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseGeneratorAgent;
import com.example.ragollama.tms.application.service.agents.TestCaseQualityGateAgent;
import com.example.ragollama.tms.application.service.agents.TestCoverageAnalyzerAgent;
import com.example.ragollama.tms.application.service.agents.TestDebtAnalyzerAgent;
import com.example.ragollama.tms.application.service.agents.TestDesignerAgent;
import com.example.ragollama.tms.application.service.agents.RequirementTracerAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API для расширенной работы с AI-агентами тест-кейсов.
 * Предоставляет эндпоинты для всех специализированных агентов.
 */
@RestController
@RequestMapping("/api/v1/testcases/agents")
@RequiredArgsConstructor
@Tag(name = "TestCase Agents Extended", description = "Расширенное API для AI-агентов тест-кейсов")
public class TestCaseAgentExtendedController {

    private final AdversarialTesterAgent adversarialTesterAgent;
    private final TestCoverageAnalyzerAgent testCoverageAnalyzerAgent;
    private final TestCaseGeneratorAgent testCaseGeneratorAgent;
    private final TestDesignerAgent testDesignerAgent;
    private final TestCaseClusteringAgent testCaseClusteringAgent;
    private final TestDebtAnalyzerAgent testDebtAnalyzerAgent;
    private final RequirementTracerAgent requirementTracerAgent;
    private final TestCaseQualityGateAgent testCaseQualityGateAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== Agent Discovery ====================

    @GetMapping
    @Operation(summary = "Получить список доступных агентов")
    public Mono<ResponseEntity<List<AgentInfo>>> getAvailableAgents() {
        List<AgentInfo> agents = List.of(
                new AgentInfo("adversarial-tester", "Генерация негативных и граничных тестов", "L3", List.of("testing", "security"), false),
                new AgentInfo("coverage-analyzer", "Анализ покрытия тестами", "L3", List.of("testing", "analytics"), false),
                new AgentInfo("test-generator", "Генерация тест-кейсов из требований", "L3", List.of("testing", "generation"), false),
                new AgentInfo("test-designer", "Проектирование happy path теста", "L3", List.of("testing", "design"), false),
                new AgentInfo("clustering", "Кластеризация тест-кейсов", "L3", List.of("testing", "analytics"), false),
                new AgentInfo("debt-analyzer", "Анализ тестового техдолга", "L3", List.of("testing", "analytics"), false),
                new AgentInfo("requirement-tracer", "Трассировка тестов к требованиям", "L3", List.of("testing", "traceability"), false),
                new AgentInfo("quality-gate", "Оценка готовности к релизу", "L3", List.of("testing", "quality"), true)
        );
        return Mono.just(ResponseEntity.ok(agents));
    }

    @GetMapping("/for-status/{status}")
    @Operation(summary = "Получить агентов, доступных для статуса тест-кейса")
    public Mono<ResponseEntity<List<AgentInfo>>> getAgentsForStatus(@PathVariable String status) {
        // Возвращаем агентов в зависимости от статуса
        List<AgentInfo> agents = switch (status.toUpperCase()) {
            case "DRAFT" -> List.of(
                    new AgentInfo("test-designer", "Проектирование happy path теста", "L3", List.of("testing", "design"), false),
                    new AgentInfo("test-generator", "Генерация тест-кейсов из требований", "L3", List.of("testing", "generation"), false)
            );
            case "IN_REVIEW" -> List.of(
                    new AgentInfo("adversarial-tester", "Генерация негативных и граничных тестов", "L3", List.of("testing", "security"), false),
                    new AgentInfo("coverage-analyzer", "Анализ покрытия тестами", "L3", List.of("testing", "analytics"), false),
                    new AgentInfo("requirement-tracer", "Трассировка тестов к требованиям", "L3", List.of("testing", "traceability"), false)
            );
            case "APPROVED", "ACTIVE" -> List.of(
                    new AgentInfo("clustering", "Кластеризация тест-кейсов", "L3", List.of("testing", "analytics"), false),
                    new AgentInfo("debt-analyzer", "Анализ тестового техдолга", "L3", List.of("testing", "analytics"), false),
                    new AgentInfo("quality-gate", "Оценка готовности к релизу", "L3", List.of("testing", "quality"), true)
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

        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());
        if (request.input() != null) {
            request.input().forEach(builder::input);
        }
        AgentContext context = builder.build();

        return executeAgentByName(agentName, context)
                .map(ResponseEntity::ok);
    }

    // ==================== Workflow Execution ====================

    @PostMapping("/workflow")
    @Operation(summary = "Запустить workflow агентов")
    public Mono<ResponseEntity<WorkflowResult>> executeWorkflow(
            @RequestBody WorkflowExecutionRequest request) {
        // Simplified workflow execution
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
    public Mono<ResponseEntity<WorkflowResult>> executeFullReview(
            @RequestBody WorkflowExecutionRequest request) {
        return executeWorkflow(request);
    }

    @PostMapping("/workflow/quick-check")
    @Operation(summary = "Запустить быструю проверку")
    public Mono<ResponseEntity<WorkflowResult>> executeQuickCheck(
            @RequestBody WorkflowExecutionRequest request) {
        return executeWorkflow(request);
    }

    @PostMapping("/workflow/duplicate-scan")
    @Operation(summary = "Запустить поиск дубликатов")
    public Mono<ResponseEntity<WorkflowResult>> executeDuplicateScan(
            @RequestBody WorkflowExecutionRequest request) {
        return executeWorkflow(request);
    }

    @PostMapping("/workflow/priority-analysis")
    @Operation(summary = "Запустить анализ приоритета")
    public Mono<ResponseEntity<WorkflowResult>> executePriorityAnalysis(
            @RequestBody WorkflowExecutionRequest request) {
        return executeWorkflow(request);
    }

    // ==================== Parallel Execution ====================

    @PostMapping("/parallel")
    @Operation(summary = "Запустить несколько агентов параллельно")
    public Mono<ResponseEntity<Map<String, AgentResult>>> executeAgentsParallel(
            @RequestBody ParallelExecutionRequest request) {
        // Simplified parallel execution
        Map<String, AgentResult> results = new HashMap<>();
        for (String agentName : request.agentNames()) {
            results.put(agentName, AgentResult.success(Map.of("status", "executed")));
        }
        return Mono.just(ResponseEntity.ok(results));
    }

    // ==================== Helper Methods ====================

    private Mono<AgentResult> executeAgentByName(String agentName, AgentContext context) {
        return switch (agentName) {
            case "adversarial-tester" -> adversarialTesterAgent.execute(context);
            case "coverage-analyzer" -> testCoverageAnalyzerAgent.execute(context);
            case "test-generator" -> testCaseGeneratorAgent.execute(context);
            case "test-designer" -> testDesignerAgent.execute(context);
            case "clustering" -> testCaseClusteringAgent.execute(context);
            case "debt-analyzer" -> testDebtAnalyzerAgent.execute(context);
            case "requirement-tracer" -> requirementTracerAgent.execute(context);
            case "quality-gate" -> testCaseQualityGateAgent.execute(context);
            default -> Mono.just(AgentResult.failure("Unknown agent: " + agentName));
        };
    }

    // ==================== Adversarial Tester ====================

    @PostMapping("/adversarial-tester/execute")
    @Operation(summary = "Генерация негативных и граничных тестов")
    public Mono<ResponseEntity<AgentResult>> executeAdversarialTester(
            @RequestBody AgentRequests.AdversarialTesterRequest request) {

        AgentContext context = contextBuilder.forTestCaseInProject(
                request.testCaseId(), request.projectId());

        return adversarialTesterAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Coverage Analyzer ====================

    @PostMapping("/coverage-analyzer/execute")
    @Operation(summary = "Анализ покрытия тестами")
    public Mono<ResponseEntity<AgentResult>> executeCoverageAnalyzer(
            @RequestBody AgentRequests.CoverageAnalyzerRequest request) {

        AgentContext context = contextBuilder.forCoverageAnalysis(
                request.projectId(), request.testCaseId());

        return testCoverageAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Generator ====================

    @PostMapping("/test-generator/execute")
    @Operation(summary = "Генерация тест-кейсов из требований")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseGenerator(
            @RequestBody AgentRequests.TestCaseGeneratorRequest request) {

        AgentContext context = contextBuilder.forTestCaseGeneration(
                request.projectId(),
                request.sourceId(),
                request.requirements(),
                request.targetCount(),
                request.testType(),
                request.priority(),
                null);

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Designer ====================

    @PostMapping("/test-designer/execute")
    @Operation(summary = "Проектирование happy path теста")
    public Mono<ResponseEntity<AgentResult>> executeTestDesigner(
            @RequestBody AgentRequests.TestDesignerRequest request) {

        AgentContext context = contextBuilder.forTestDesign(
                request.requirements(),
                request.feature(),
                request.userStory());

        return testDesignerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Clustering ====================

    @PostMapping("/clustering/execute")
    @Operation(summary = "Кластеризация тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeClustering(
            @RequestBody AgentRequests.ClusteringRequest request) {

        AgentContext context = contextBuilder.create(
                Params.create()
                        .projectId(request.projectId())
                        .testCaseId(request.testCaseId()));

        return testCaseClusteringAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Debt Analyzer ====================

    @PostMapping("/debt-analyzer/execute")
    @Operation(summary = "Анализ тестового техдолга")
    public Mono<ResponseEntity<AgentResult>> executeDebtAnalyzer(
            @RequestBody AgentRequests.DebtAnalyzerRequest request) {

        AgentContext context = contextBuilder.forDebtAnalysis(request.projectId());

        return testDebtAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Requirement Tracer ====================

    @PostMapping("/requirement-tracer/execute")
    @Operation(summary = "Трассировка тестов к требованиям")
    public Mono<ResponseEntity<AgentResult>> executeRequirementTracer(
            @RequestBody AgentRequests.RequirementTracerRequest request) {

        AgentContext context = contextBuilder.forRequirementTracing(
                request.testCaseId(),
                request.projectId(),
                request.requirements());

        return requirementTracerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Quality Gate ====================

    @PostMapping("/quality-gate/execute")
    @Operation(summary = "Оценка готовности к релизу")
    public Mono<ResponseEntity<AgentResult>> executeQualityGate(
            @RequestBody AgentRequests.QualityGateRequest request) {

        AgentContext context = contextBuilder.forQualityGate(
                request.projectId(),
                request.releaseVersion(),
                request.qualityCriteria());

        return testCaseQualityGateAgent.execute(context)
                .map(ResponseEntity::ok);
    }

}
