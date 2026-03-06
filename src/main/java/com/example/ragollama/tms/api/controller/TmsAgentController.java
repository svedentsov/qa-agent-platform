package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST API для AI-агентов TMS по пути /api/tms/agents/.
 * Обеспечивает совместимость с фронтендом.
 */
@Slf4j
@RestController
@RequestMapping("/api/tms/agents")
@RequiredArgsConstructor
@Tag(name = "TMS Agents", description = "API для AI-агентов системы управления тестированием")
public class TmsAgentController {

    private final UniversalTestCaseAnalyzerAgent testCaseAnalyzerAgent;
    private final UniversalTestCaseGeneratorAgent testCaseGeneratorAgent;
    private final UniversalProjectAnalyticsAgent projectAnalyticsAgent;
    private final UniversalTestCaseQualityGateAgent qualityGateAgent;
    private final UniversalTestCaseSimilarityAgent similarityAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== Generic Execute ====================

    @PostMapping("/{agentName}/execute")
    @Operation(summary = "Запуск агента по имени")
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
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Agent execution failed: " + e.getMessage())));
                });
    }

    // ==================== Adversarial Tester (now Analyzer) ====================

    @PostMapping("/adversarial-tester/execute")
    @Operation(summary = "Генерация негативных и граничных тестов")
    public Mono<ResponseEntity<AgentResult>> executeAdversarialTester(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing adversarial-tester for testCaseId: {}", request.testCaseId());

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "AUTO")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing adversarial-tester: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Adversarial tester failed: " + e.getMessage())));
                });
    }

    // ==================== Coverage Analyzer ====================

    @PostMapping("/coverage-analyzer/execute")
    @Operation(summary = "Анализ покрытия тестами")
    public Mono<ResponseEntity<AgentResult>> executeCoverageAnalyzer(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing coverage-analyzer for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("testCaseId", request.testCaseId())
                .input("analysisType", UniversalProjectAnalyticsAgent.COVERAGE)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing coverage-analyzer: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Coverage analyzer failed: " + e.getMessage())));
                });
    }

    // ==================== Test Generator ====================

    @PostMapping("/test-generator/execute")
    @Operation(summary = "Генерация тест-кейсов из требований")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseGenerator(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing test-generator for projectId: {}", request.projectId());

        Map<String, Object> input = request.input() != null ? request.input() : new HashMap<>();
        String requirements = input.containsKey("requirements") ? input.get("requirements").toString() : null;
        Integer targetCount = input.containsKey("targetCount") ?
                Integer.valueOf(input.get("targetCount").toString()) : 1;
        String testType = input.containsKey("testType") ? input.get("testType").toString() : "POSITIVE";

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("requirementsText", requirements)
                .input("count", targetCount)
                .input("testTypes", List.of(testType))
                .build();

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing test-generator: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Test generator failed: " + e.getMessage())));
                });
    }

    // ==================== Test Designer ====================

    @PostMapping("/test-designer/execute")
    @Operation(summary = "Проектирование happy path теста")
    public Mono<ResponseEntity<AgentResult>> executeTestDesigner(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing test-designer");

        Map<String, Object> input = request.input() != null ? request.input() : new HashMap<>();
        String requirements = input.containsKey("requirements") ? input.get("requirements").toString() : null;
        String feature = input.containsKey("feature") ? input.get("feature").toString() : null;
        String userStory = input.containsKey("userStory") ? input.get("userStory").toString() : null;

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("requirementsText", requirements)
                .input("feature", feature)
                .input("userStory", userStory)
                .input("count", 1)
                .build();

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing test-designer: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Test designer failed: " + e.getMessage())));
                });
    }

    // ==================== Clustering ====================

    @PostMapping("/clustering/execute")
    @Operation(summary = "Кластеризация тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeClustering(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing clustering for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("testCaseId", request.testCaseId())
                .input("analysisType", UniversalProjectAnalyticsAgent.CLUSTERING)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing clustering: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Clustering failed: " + e.getMessage())));
                });
    }

    // ==================== Debt Analyzer ====================

    @PostMapping("/debt-analyzer/execute")
    @Operation(summary = "Анализ тестового техдолга")
    public Mono<ResponseEntity<AgentResult>> executeDebtAnalyzer(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing debt-analyzer for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("analysisType", UniversalProjectAnalyticsAgent.DEBT)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing debt-analyzer: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Debt analyzer failed: " + e.getMessage())));
                });
    }

    // ==================== Requirement Tracer ====================

    @PostMapping("/requirement-tracer/execute")
    @Operation(summary = "Трассировка тестов к требованиям")
    public Mono<ResponseEntity<AgentResult>> executeRequirementTracer(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing requirement-tracer for testCaseId: {}", request.testCaseId());

        Map<String, Object> input = request.input() != null ? request.input() : new HashMap<>();
        String requirements = input.containsKey("requirements") ?
                input.get("requirements").toString() : null;

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("requirements", requirements)
                .input("mode", "AUTO")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing requirement-tracer: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Requirement tracer failed: " + e.getMessage())));
                });
    }

    // ==================== Quality Gate ====================

    @PostMapping("/quality-gate/execute")
    @Operation(summary = "Оценка готовности к релизу")
    public Mono<ResponseEntity<AgentResult>> executeQualityGate(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing quality-gate for projectId: {}", request.projectId());

        Map<String, Object> input = request.input() != null ? request.input() : new HashMap<>();
        String releaseVersion = input.containsKey("releaseVersion") ?
                input.get("releaseVersion").toString() : null;
        @SuppressWarnings("unchecked")
        Map<String, Object> qualityCriteria = input.containsKey("qualityCriteria") ?
                (Map<String, Object>) input.get("qualityCriteria") : null;

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("releaseVersion", releaseVersion)
                .input("qualityCriteria", qualityCriteria)
                .build();

        return qualityGateAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing quality-gate: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Quality gate failed: " + e.getMessage())));
                });
    }

    // ==================== Similarity / Deduplication ====================

    @PostMapping("/similarity/execute")
    @Operation(summary = "Поиск похожих тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeSimilarity(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing similarity for testCaseId: {}", request.testCaseId());

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("mode", "AUTO")
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing similarity: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Similarity failed: " + e.getMessage())));
                });
    }

    @PostMapping("/deduplication/execute")
    @Operation(summary = "Поиск дубликатов тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> executeDeduplication(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing deduplication for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("mode", "AUTO")
                .input("analysisType", "DeduplicationSkill")
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Error executing deduplication: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Deduplication failed: " + e.getMessage())));
                });
    }

    // ==================== Helper Methods ====================

    private Mono<AgentResult> executeAgentByName(String agentName, AgentContext context) {
        return switch (agentName) {
            case "adversarial-tester", "analyzer" -> testCaseAnalyzerAgent.execute(context);
            case "coverage-analyzer", "analytics" -> projectAnalyticsAgent.execute(context);
            case "test-generator", "generator" -> testCaseGeneratorAgent.execute(context);
            case "test-designer", "designer" -> testCaseGeneratorAgent.execute(context);
            case "clustering" -> projectAnalyticsAgent.execute(context);
            case "debt-analyzer" -> projectAnalyticsAgent.execute(context);
            case "requirement-tracer" -> testCaseAnalyzerAgent.execute(context);
            case "quality-gate" -> qualityGateAgent.execute(context);
            case "similarity", "deduplication" -> similarityAgent.execute(context);
            default -> Mono.just(AgentResult.failure("Unknown agent: " + agentName));
        };
    }
}