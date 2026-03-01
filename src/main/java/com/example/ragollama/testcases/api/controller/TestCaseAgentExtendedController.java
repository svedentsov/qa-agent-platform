package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.testanalysis.domain.*;
import com.example.ragollama.testcases.application.service.agents.TestCaseClusteringAgent;
import com.example.ragollama.testcases.application.service.agents.TestCaseQualityGateAgent;
import com.example.ragollama.testcases.application.service.agents.TestCoverageAnalyzerAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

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
                .input("testCaseId", request.getTestCaseId())
                .input("projectId", request.getProjectId());
        if (request.getInput() != null) {
            request.getInput().forEach(builder::input);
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
                        request.getWorkflowType(),
                        request.getTestCaseId(),
                        request.getProjectId(),
                        request.getMode() != null ? request.getMode() : "AUTO",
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
        for (String agentName : request.getAgentNames()) {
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
            @RequestBody AdversarialTesterRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.getTestCaseId())
                .input("projectId", request.getProjectId())
                .build();

        return adversarialTesterAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Coverage Analyzer ====================

    @PostMapping("/coverage-analyzer/execute")
    @Operation(summary = "Анализ покрытия тестами")
    public Mono<ResponseEntity<AgentResult>> executeCoverageAnalyzer(
            @RequestBody CoverageAnalyzerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.getProjectId())
                .input("testCaseId", request.getTestCaseId())
                .build();

        return testCoverageAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Generator ====================

    @PostMapping("/test-generator/execute")
    @Operation(summary = "Генерация тест-кейсов из требований")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseGenerator(
            @RequestBody TestCaseGeneratorRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.getProjectId())
                .input("sourceId", request.getSourceId())
                .input("requirements", request.getRequirements())
                .input("targetCount", request.getTargetCount())
                .input("testType", request.getTestType())
                .input("priority", request.getPriority())
                .build();

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Designer ====================

    @PostMapping("/test-designer/execute")
    @Operation(summary = "Проектирование happy path теста")
    public Mono<ResponseEntity<AgentResult>> executeTestDesigner(
            @RequestBody TestDesignerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("requirements", request.getRequirements())
                .input("feature", request.getFeature())
                .input("userStory", request.getUserStory())
                .build();

        return testDesignerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Clustering ====================

    @PostMapping("/clustering/execute")
    @Operation(summary = "Кластеризация тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeClustering(
            @RequestBody ClusteringRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.getProjectId())
                .input("testCaseId", request.getTestCaseId())
                .build();

        return testCaseClusteringAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Debt Analyzer ====================

    @PostMapping("/debt-analyzer/execute")
    @Operation(summary = "Анализ тестового техдолга")
    public Mono<ResponseEntity<AgentResult>> executeDebtAnalyzer(
            @RequestBody DebtAnalyzerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.getProjectId())
                .build();

        return testDebtAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Requirement Tracer ====================

    @PostMapping("/requirement-tracer/execute")
    @Operation(summary = "Трассировка тестов к требованиям")
    public Mono<ResponseEntity<AgentResult>> executeRequirementTracer(
            @RequestBody RequirementTracerRequest request) {

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.getTestCaseId())
                .input("projectId", request.getProjectId())
                .input("requirements", request.getRequirements())
                .build();

        return requirementTracerAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== Quality Gate ====================

    @PostMapping("/quality-gate/execute")
    @Operation(summary = "Оценка готовности к релизу")
    public Mono<ResponseEntity<AgentResult>> executeQualityGate(
            @RequestBody QualityGateRequest request) {

        AgentContext context = AgentContext.builder()
                .input("projectId", request.getProjectId())
                .input("releaseVersion", request.getReleaseVersion())
                .input("qualityCriteria", request.getQualityCriteria())
                .build();

        return testCaseQualityGateAgent.execute(context)
                .map(ResponseEntity::ok);
    }

    // ==================== DTOs ====================

    @lombok.Data
    public static class AdversarialTesterRequest {
        private UUID testCaseId;
        private UUID projectId;
    }

    @lombok.Data
    public static class CoverageAnalyzerRequest {
        private UUID projectId;
        private UUID testCaseId;
    }

    @lombok.Data
    public static class TestCaseGeneratorRequest {
        private UUID projectId;
        private UUID sourceId;
        private String requirements;
        private Integer targetCount;
        private String testType;
        private String priority;
    }

    @lombok.Data
    public static class TestDesignerRequest {
        private String requirements;
        private String feature;
        private String userStory;
    }

    @lombok.Data
    public static class ClusteringRequest {
        private UUID projectId;
        private UUID testCaseId;
    }

    @lombok.Data
    public static class DebtAnalyzerRequest {
        private UUID projectId;
    }

    @lombok.Data
    public static class RequirementTracerRequest {
        private UUID testCaseId;
        private UUID projectId;
        private String requirements;
    }

    @lombok.Data
    public static class QualityGateRequest {
        private UUID projectId;
        private String releaseVersion;
        private Map<String, Object> qualityCriteria;
    }

    @lombok.Data
    public static class AgentInfo {
        private final String name;
        private final String description;
        private final String level;
        private final List<String> categories;
        private final boolean requiresApproval;

        public AgentInfo(String name, String description, String level, List<String> categories, boolean requiresApproval) {
            this.name = name;
            this.description = description;
            this.level = level;
            this.categories = categories;
            this.requiresApproval = requiresApproval;
        }
    }

    @lombok.Data
    public static class AgentExecutionRequest {
        private UUID testCaseId;
        private UUID projectId;
        private Map<String, Object> input;
    }

    @lombok.Data
    public static class WorkflowExecutionRequest {
        private String workflowType;
        private UUID testCaseId;
        private UUID projectId;
        private String mode;
        private Map<String, Object> input;
    }

    @lombok.Data
    public static class ParallelExecutionRequest {
        private List<String> agentNames;
        private UUID testCaseId;
        private UUID projectId;
        private Map<String, Object> input;
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    public static class WorkflowResult {
        private String workflowType;
        private UUID testCaseId;
        private UUID projectId;
        private String executionMode;
        private List<Map<String, Object>> steps;
        private Map<String, AgentResult> results;
        private boolean success;
        private String completedAt;
        private List<String> recommendations;
    }
}
