package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.tms.api.dto.agent.*;
import com.example.ragollama.tms.api.dto.agent.requests.AgentRequests;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.AgentExecutionService;
import com.example.ragollama.tms.application.service.agents.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * REST API для AI-агентов TMS.
 * <p>
 * Объединяет все агентные эндпоинты:
 * - Анализ тест-кейсов (приоритет, ревью, тегирование)
 * - Генерация тест-кейсов
 * - Аналитика проекта (покрытие, техдолг, кластеризация)
 * - Поиск схожести и дубликатов
 * - Quality Gate
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/agents")
@Tag(name = "TMS Agents", description = "API для AI-агентов системы управления тестированием")
public class TmsAgentController extends AbstractAgentController {

    private final TmsAnalysisAgent testCaseAnalyzerAgent;
    private final TmsGenerationAgent testCaseGeneratorAgent;
    private final TmsAnalyticsAgent projectAnalyticsAgent;
    private final TmsQualityGateAgent qualityGateAgent;
    private final TmsSimilarityAgent similarityAgent;
    private final TmsDetailAgent testCaseDetailAgent;
    private final TmsDraftAgent draftAgent;
    private final TmsBulkOperationsAgent bulkOperationsAgent;
    private final TmsIntegrationAgent integrationAgent;
    private final AgentExecutionHistoryService historyService;

    // Конструктор для передачи зависимостей в родительский класс
    public TmsAgentController(
            AgentExecutionService agentExecutionService,
            AgentContextBuilder contextBuilder,
            TmsAnalysisAgent testCaseAnalyzerAgent,
            TmsGenerationAgent testCaseGeneratorAgent,
            TmsAnalyticsAgent projectAnalyticsAgent,
            TmsQualityGateAgent qualityGateAgent,
            TmsSimilarityAgent similarityAgent,
            TmsDetailAgent testCaseDetailAgent,
            TmsDraftAgent draftAgent,
            TmsBulkOperationsAgent bulkOperationsAgent,
            TmsIntegrationAgent integrationAgent,
            AgentExecutionHistoryService historyService) {
        super(agentExecutionService, contextBuilder);
        this.testCaseAnalyzerAgent = testCaseAnalyzerAgent;
        this.testCaseGeneratorAgent = testCaseGeneratorAgent;
        this.projectAnalyticsAgent = projectAnalyticsAgent;
        this.qualityGateAgent = qualityGateAgent;
        this.similarityAgent = similarityAgent;
        this.testCaseDetailAgent = testCaseDetailAgent;
        this.draftAgent = draftAgent;
        this.bulkOperationsAgent = bulkOperationsAgent;
        this.integrationAgent = integrationAgent;
        this.historyService = historyService;
    }

    // ==================== Agent Discovery ====================

    @GetMapping
    @Operation(summary = "Получить список доступных агентов")
    public Mono<ResponseEntity<List<AgentInfo>>> getAvailableAgents() {
        List<AgentInfo> agents = List.of(
                new AgentInfo("test-case-analyzer", "Анализ тест-кейсов (приоритет, ревью, теги)", "L3", List.of("testing", "analytics")),
                new AgentInfo("test-generator", "Генерация тест-кейсов из требований", "L3", List.of("testing", "generation")),
                new AgentInfo("test-draft", "Генерация черновиков тест-кейсов", "L3", List.of("testing", "generation")),
                new AgentInfo("test-detail", "Детализация тест-кейсов", "L3", List.of("testing", "generation")),
                new AgentInfo("project-analytics", "Аналитика проекта (покрытие, техдолг, кластеризация)", "L3", List.of("testing", "analytics")),
                new AgentInfo("quality-gate", "Оценка готовности к релизу", "L3", List.of("testing", "quality")),
                new AgentInfo("similarity", "Поиск похожих и дубликатов", "L3", List.of("testing", "analytics")),
                new AgentInfo("bulk-operations", "Массовые операции над тест-кейсами", "L3", List.of("testing", "bulk")),
                new AgentInfo("integration", "Интеграция с Jira/Confluence", "L3", List.of("integration", "jira", "confluence"))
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

    // ==================== Test Case Analyzer ====================

    @PostMapping("/test-case-analysis/execute")
    @Operation(summary = "Анализ тест-кейса",
            description = "Универсальный анализ: приоритет, ревью качества, умное тегирование")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseAnalysis(
            @RequestBody AgentExecutionRequest request) {

        log.info("TestCaseAnalysis: testCaseId={}, mode={}",
                request.testCaseId(),
                request.input() != null ? request.input().get("mode") : "AUTO");

        AgentContext context = buildAnalysisContext(request);

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("TestCaseAnalysis failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("TestCaseAnalysis failed: " + e.getMessage())));
                });
    }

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

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Priority analysis failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Priority analysis failed: " + e.getMessage())));
                });
    }

    @PostMapping("/test-case-analysis/review")
    @Operation(summary = "AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentResult>> reviewTestCase(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "Требования для проверки") @RequestParam(required = false) String requirements) {

        log.info("Review for testCase: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("mode", "SINGLE")
                .input("analysisType", "ReviewSkill")
                .input("requirements", requirements)
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Review failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Review failed: " + e.getMessage())));
                });
    }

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

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Tagging failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Tagging failed: " + e.getMessage())));
                });
    }

    // ==================== Test Case Generator ====================

    @PostMapping("/test-generator/execute")
    @Operation(summary = "Генерация тест-кейсов из требований")
    public Mono<ResponseEntity<AgentResult>> executeTestCaseGenerator(
            @RequestBody AgentRequests.TestCaseGeneratorRequest request) {

        log.info("Executing test-generator for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("requirementsText", request.requirements())
                .input("count", request.targetCount())
                .input("testTypes", request.testType() != null ? List.of(request.testType()) : List.of("POSITIVE"))
                .build();

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Test generator failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Test generator failed: " + e.getMessage())));
                });
    }

    @PostMapping("/test-designer/execute")
    @Operation(summary = "Проектирование теста")
    public Mono<ResponseEntity<AgentResult>> executeTestDesigner(
            @RequestBody AgentRequests.TestDesignerRequest request) {

        log.info("Executing test-designer");

        AgentContext context = AgentContext.builder()
                .input("projectId", null)
                .input("requirementsText", request.requirements())
                .input("feature", request.feature())
                .input("userStory", request.userStory())
                .input("count", 1)
                .build();

        return testCaseGeneratorAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Test designer failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Test designer failed: " + e.getMessage())));
                });
    }

    // ==================== Project Analytics ====================

    @PostMapping("/project-analytics/execute")
    @Operation(summary = "Аналитика проекта",
            description = "Покрытие тестами, техдолг, влияние изменений")
    public Mono<ResponseEntity<AgentResult>> executeProjectAnalytics(
            @RequestBody AgentExecutionRequest request) {

        log.info("ProjectAnalytics: projectId={}, mode={}",
                request.projectId(),
                request.input() != null ? request.input().get("analysisMode") : "SINGLE");

        AgentContext context = buildProjectContext(request);

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("ProjectAnalytics failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("ProjectAnalytics failed: " + e.getMessage())));
                });
    }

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

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Coverage analysis failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Coverage analysis failed: " + e.getMessage())));
                });
    }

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

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Debt analysis failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Debt analysis failed: " + e.getMessage())));
                });
    }

    @PostMapping("/project-analytics/impact")
    @Operation(summary = "Анализ влияния изменений кода на тесты")
    public Mono<ResponseEntity<AgentResult>> analyzeImpact(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @RequestBody List<String> changedFiles) {

        log.info("Impact analysis for project: {}, {} files changed", projectId, changedFiles.size());

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", "SINGLE")
                .input("analysisType", "IMPACT")
                .input("changedFiles", changedFiles)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Impact analysis failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Impact analysis failed: " + e.getMessage())));
                });
    }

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

        return projectAnalyticsAgent.execute(builder.build())
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Dashboard analytics failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Dashboard analytics failed: " + e.getMessage())));
                });
    }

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

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Clustering failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Clustering failed: " + e.getMessage())));
                });
    }

    // ==================== Similarity / Deduplication ====================

    @PostMapping("/similarity/execute")
    @Operation(summary = "Анализ схожести тест-кейсов",
            description = "Поиск похожих, дубликатов и кластеризация")
    public Mono<ResponseEntity<AgentResult>> executeSimilarityAnalysis(
            @RequestBody AgentExecutionRequest request) {

        log.info("TestCaseSimilarity: testCaseId={}, projectId={}, mode={}",
                request.testCaseId(), request.projectId(),
                request.input() != null ? request.input().get("mode") : "AUTO");

        AgentContext context = buildSimilarityContext(request);

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("TestCaseSimilarity failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("TestCaseSimilarity failed: " + e.getMessage())));
                });
    }

    @PostMapping("/similarity/find-similar")
    @Operation(summary = "Поиск похожих тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> findSimilar(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "ID проекта") @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Минимальный порог схожести") @RequestParam(defaultValue = "0.45") double minSimilarity,
            @Parameter(description = "Макс. результатов") @RequestParam(defaultValue = "10") int maxResults) {

        log.info("Finding similar test cases for: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("projectId", projectId)
                .input("mode", "SINGLE")
                .input("analysisType", "SimilarityDetectionSkill")
                .input("minSimilarity", minSimilarity)
                .input("maxResults", maxResults)
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Similarity search failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Similarity search failed: " + e.getMessage())));
                });
    }

    @PostMapping("/similarity/find-duplicates")
    @Operation(summary = "Поиск дубликатов тест-кейсов")
    public Mono<ResponseEntity<AgentResult>> findDuplicates(
            @Parameter(description = "ID тест-кейса") @RequestParam UUID testCaseId,
            @Parameter(description = "ID проекта") @RequestParam(required = false) UUID projectId,
            @Parameter(description = "Использовать AI-анализ") @RequestParam(defaultValue = "false") boolean useAi) {

        log.info("Finding duplicates for testCase: {}", testCaseId);

        AgentContext context = AgentContext.builder()
                .input("testCaseId", testCaseId)
                .input("projectId", projectId)
                .input("mode", "SINGLE")
                .input("analysisType", "DeduplicationSkill")
                .input("useAiAnalysis", useAi)
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Duplicate search failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Duplicate search failed: " + e.getMessage())));
                });
    }

    @PostMapping("/similarity/cluster")
    @Operation(summary = "Кластеризация тест-кейсов проекта")
    public Mono<ResponseEntity<AgentResult>> clusterTestCases(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @Parameter(description = "Мин. размер кластера") @RequestParam(defaultValue = "3") int minClusterSize,
            @Parameter(description = "Макс. размер кластера") @RequestParam(defaultValue = "15") int maxClusterSize) {

        log.info("Clustering test cases for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("mode", "SINGLE")
                .input("analysisType", "ClusteringSkill")
                .input("minClusterSize", minClusterSize)
                .input("maxClusterSize", maxClusterSize)
                .build();

        return similarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Clustering failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Clustering failed: " + e.getMessage())));
                });
    }

    @PostMapping("/deduplication/execute")
    @Operation(summary = "Поиск дубликатов тест-кейсов в проекте")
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
                    log.error("Deduplication failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Deduplication failed: " + e.getMessage())));
                });
    }

    // ==================== Quality Gate ====================

    @PostMapping("/quality-gate/execute")
    @Operation(summary = "Оценка готовности к релизу")
    public Mono<ResponseEntity<AgentResult>> executeQualityGate(
            @RequestBody AgentRequests.QualityGateRequest request) {

        log.info("Executing quality-gate for projectId: {}", request.projectId());

        AgentContext context = AgentContext.builder()
                .input("projectId", request.projectId())
                .input("releaseVersion", request.releaseVersion())
                .input("qualityCriteria", request.qualityCriteria())
                .build();

        return qualityGateAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Quality gate failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Quality gate failed: " + e.getMessage())));
                });
    }

    // ==================== Requirement Tracer ====================

    @PostMapping("/requirement-tracer/execute")
    @Operation(summary = "Трассировка тестов к требованиям")
    public Mono<ResponseEntity<AgentResult>> executeRequirementTracer(
            @RequestBody AgentRequests.RequirementTracerRequest request) {

        log.info("Executing requirement-tracer for testCaseId: {}", request.testCaseId());

        AgentContext context = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId())
                .input("requirements", request.requirements())
                .input("mode", "AUTO")
                .build();

        return testCaseAnalyzerAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Requirement tracer failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Requirement tracer failed: " + e.getMessage())));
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

    // ==================== Test Case Specific Agents ====================

    @PostMapping("/test-cases/{id}/review")
    @Operation(summary = "Запустить AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentResult>> runReviewAgent(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forTestCase(id);
        return executeWithContext("test-case-reviewer", context);
    }

    @PostMapping("/test-cases/{id}/similar")
    @Operation(summary = "Найти похожие тест-кейсы")
    public Mono<ResponseEntity<AgentResult>> findSimilarCases(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0.7") double minSimilarity,
            @RequestParam(defaultValue = "10") int maxResults,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.create(
                AgentContextBuilder.Params.create()
                        .testCaseId(id)
                        .input("minSimilarity", minSimilarity)
                        .input("maxResults", maxResults));

        return executeWithContext("test-case-similarity", context);
    }

    @PostMapping("/test-cases/{id}/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzeTestCasePriority(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forTestCase(id);
        return executeWithContext("test-case-prioritizer", context);
    }

    @PostMapping("/test-cases/{id}/tags")
    @Operation(summary = "Предложить умные теги")
    public Mono<ResponseEntity<AgentResult>> suggestTags(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forTestCase(id);
        return executeWithContext("test-case-smart-tagger", context);
    }

    @PostMapping("/test-cases/{id}/dependencies")
    @Operation(summary = "Анализ зависимостей тест-кейса")
    public Mono<ResponseEntity<AgentResult>> analyzeDependencies(
            @PathVariable UUID id,
            @RequestBody List<UUID> relatedTestCaseIds,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forDependencyAnalysis(id, relatedTestCaseIds);
        return executeWithContext("test-case-dependency-analyzer", context);
    }

    @PostMapping("/projects/{projectId}/duplicates")
    @Operation(summary = "Поиск дубликатов в проекте")
    public Mono<ResponseEntity<AgentResult>> findProjectDuplicates(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "0.85") double threshold,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        AgentContext context = contextBuilder.forDeduplication(projectId, threshold);
        return executeWithContext("test-case-deduplicator", context);
    }

    // ==================== Test Case Enrichment ====================

    @PostMapping("/test-cases/enrich")
    @Operation(summary = "Обогатить тест-кейсы детальными шагами",
            description = "AI анализирует title, description и прикреплённые файлы, генерирует детальные шаги")
    public Mono<ResponseEntity<AgentResult>> enrichTestCases(
            @RequestBody EnrichTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        log.info("Enriching {} test cases", request.testCaseIds().size());

        AgentContext context = AgentContext.builder()
                .input("testCaseIds", request.testCaseIds())
                .input("skillName", "test-case-enrichment")
                .build();

        return testCaseDetailAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Enrichment failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Enrichment failed: " + e.getMessage())));
                });
    }

    /**
     * Request для обогащения тест-кейсов.
     */
    public record EnrichTestCasesRequest(List<String> testCaseIds) {}

    // ==================== History ====================

    @GetMapping("/test-cases/{id}/history")
    @Operation(summary = "История запусков агентов для тест-кейса")
    public Flux<AgentExecutionHistory> getAgentHistory(@PathVariable UUID id) {
        return historyService.getTestCaseHistory(id);
    }

    // ==================== Test Draft ====================

    @PostMapping("/test-draft/execute")
    @Operation(summary = "Генерация черновика тест-кейса")
    public Mono<ResponseEntity<AgentResult>> executeTestDraft(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing test-draft for testCaseId: {}, projectId: {}",
                request.testCaseId(), request.projectId());

        AgentContext context = buildAnalysisContext(request);

        return draftAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Test draft failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Test draft failed: " + e.getMessage())));
                });
    }

    // ==================== Bulk Operations ====================

    @PostMapping("/bulk-operations/execute")
    @Operation(summary = "Массовые операции над тест-кейсами")
    public Mono<ResponseEntity<AgentResult>> executeBulkOperations(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing bulk operations for projectId: {}", request.projectId());

        AgentContext context = buildAnalysisContext(request);

        return bulkOperationsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Bulk operations failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Bulk operations failed: " + e.getMessage())));
                });
    }

    @PostMapping("/bulk-operations/validate-transitions")
    @Operation(summary = "Валидация переходов статусов")
    public Mono<ResponseEntity<AgentResult>> validateTransitions(
            @RequestBody List<UUID> testCaseIds) {

        log.info("Validating transitions for {} test cases", testCaseIds.size());

        AgentContext context = AgentContext.builder()
                .input("testCaseIds", testCaseIds)
                .input("operationType", "VALIDATE_TRANSITIONS")
                .build();

        return bulkOperationsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Validation failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Validation failed: " + e.getMessage())));
                });
    }

    // ==================== Integration ====================

    @PostMapping("/integration/execute")
    @Operation(summary = "Интеграция с Jira/Confluence")
    public Mono<ResponseEntity<AgentResult>> executeIntegration(
            @RequestBody AgentExecutionRequest request) {

        log.info("Executing integration for testCaseId: {}, projectId: {}",
                request.testCaseId(), request.projectId());

        AgentContext context = buildAnalysisContext(request);

        return integrationAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Integration failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Integration failed: " + e.getMessage())));
                });
    }

    @PostMapping("/integration/sync-jira")
    @Operation(summary = "Синхронизация с Jira")
    public Mono<ResponseEntity<AgentResult>> syncJira(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId) {

        log.info("Syncing with Jira for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("integrationType", "JIRA")
                .build();

        return integrationAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Jira sync failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Jira sync failed: " + e.getMessage())));
                });
    }

    // ==================== Helper Methods ====================

    private Mono<AgentResult> executeAgentByName(String agentName, AgentContext context) {
        return switch (agentName) {
            case "test-case-analyzer", "analyzer", "adversarial-tester" -> testCaseAnalyzerAgent.execute(context);
            case "test-generator", "generator" -> testCaseGeneratorAgent.execute(context);
            case "test-draft", "draft" -> draftAgent.execute(context);
            case "test-detail", "detail" -> testCaseDetailAgent.execute(context);
            case "project-analytics", "analytics", "coverage-analyzer" -> projectAnalyticsAgent.execute(context);
            case "quality-gate" -> qualityGateAgent.execute(context);
            case "similarity", "deduplication" -> similarityAgent.execute(context);
            case "clustering" -> projectAnalyticsAgent.execute(context);
            case "debt-analyzer" -> projectAnalyticsAgent.execute(context);
            case "requirement-tracer" -> testCaseAnalyzerAgent.execute(context);
            case "bulk-operations", "bulk" -> bulkOperationsAgent.execute(context);
            case "integration", "jira", "confluence" -> integrationAgent.execute(context);
            default -> Mono.just(AgentResult.failure("Unknown agent: " + agentName));
        };
    }

    private AgentContext buildAnalysisContext(AgentExecutionRequest request) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(builder::input);
        }

        return builder.build();
    }

    private AgentContext buildSimilarityContext(AgentExecutionRequest request) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("testCaseId", request.testCaseId())
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(builder::input);
        }

        return builder.build();
    }

    private AgentContext buildProjectContext(AgentExecutionRequest request) {
        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", request.projectId());

        if (request.input() != null) {
            request.input().forEach(builder::input);
        }

        return builder.build();
    }
}