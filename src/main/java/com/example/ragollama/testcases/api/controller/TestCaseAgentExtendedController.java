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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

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
}