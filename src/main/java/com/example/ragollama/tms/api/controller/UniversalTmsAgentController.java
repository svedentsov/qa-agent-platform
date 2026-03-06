package com.example.ragollama.tms.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.api.dto.agent.AgentExecutionRequest;
import com.example.ragollama.tms.application.service.AgentContextBuilder;
import com.example.ragollama.tms.application.service.agents.UniversalTestCaseAnalyzerAgent;
import com.example.ragollama.tms.application.service.agents.UniversalTestCaseSimilarityAgent;
import com.example.ragollama.tms.application.service.agents.UniversalProjectAnalyticsAgent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
 * REST API для универсальных AI-агентов TMS.
 * <p>
 * Предоставляет эндпоинты для:
 * - UniversalTestCaseAnalyzerAgent: анализ тест-кейсов (приоритет, ревью, тегирование)
 * - UniversalTestCaseSimilarityAgent: поиск схожести и дубликатов
 * - UniversalProjectAnalyticsAgent: аналитика проекта (покрытие, техдолг, влияние)
 */
@Slf4j
@RestController
@RequestMapping("/api/tms/agents/universal")
@RequiredArgsConstructor
@Tag(name = "TMS Universal Agents", description = "API для универсальных AI-агентов TMS с динамической загрузкой Skills")
public class UniversalTmsAgentController {

    private final UniversalTestCaseAnalyzerAgent testCaseAnalyzerAgent;
    private final UniversalTestCaseSimilarityAgent testCaseSimilarityAgent;
    private final UniversalProjectAnalyticsAgent projectAnalyticsAgent;
    private final AgentContextBuilder contextBuilder;

    // ==================== TestCaseAnalyzer ====================

    /**
     * Анализ тест-кейса (приоритет, ревью, тегирование).
     */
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

    /**
     * Быстрый анализ приоритета тест-кейса.
     */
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

    /**
     * Быстрое ревью тест-кейса.
     */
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

    /**
     * Быстрое тегирование тест-кейса.
     */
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

    // ==================== TestCaseSimilarity ====================

    /**
     * Поиск схожести и дубликатов.
     */
    @PostMapping("/test-case-similarity/execute")
    @Operation(summary = "Анализ схожести тест-кейсов",
            description = "Поиск похожих, дубликатов и кластеризация")
    public Mono<ResponseEntity<AgentResult>> executeSimilarityAnalysis(
            @RequestBody AgentExecutionRequest request) {

        log.info("TestCaseSimilarity: testCaseId={}, projectId={}, mode={}",
                request.testCaseId(), request.projectId(),
                request.input() != null ? request.input().get("mode") : "AUTO");

        AgentContext context = buildSimilarityContext(request);

        return testCaseSimilarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("TestCaseSimilarity failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("TestCaseSimilarity failed: " + e.getMessage())));
                });
    }

    /**
     * Быстрый поиск похожих тест-кейсов.
     */
    @PostMapping("/test-case-similarity/find-similar")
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

        return testCaseSimilarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Similarity search failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Similarity search failed: " + e.getMessage())));
                });
    }

    /**
     * Быстрый поиск дубликатов.
     */
    @PostMapping("/test-case-similarity/find-duplicates")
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

        return testCaseSimilarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Duplicate search failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Duplicate search failed: " + e.getMessage())));
                });
    }

    /**
     * Кластеризация тест-кейсов проекта.
     */
    @PostMapping("/test-case-similarity/cluster")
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

        return testCaseSimilarityAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Clustering failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Clustering failed: " + e.getMessage())));
                });
    }

    // ==================== ProjectAnalyticsAgent ====================

    /**
     * Аналитика проекта.
     */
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

    /**
     * Анализ влияния изменений кода.
     */
    @PostMapping("/project-analytics/impact")
    @Operation(summary = "Анализ влияния изменений кода на тесты")
    public Mono<ResponseEntity<AgentResult>> analyzeImpact(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @RequestBody List<String> changedFiles) {

        log.info("Impact analysis for project: {}, {} files changed", projectId, changedFiles.size());

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", UniversalProjectAnalyticsAgent.MODE_SINGLE)
                .input("analysisType", UniversalProjectAnalyticsAgent.IMPACT)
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

    /**
     * Анализ покрытия тестами.
     */
    @PostMapping("/project-analytics/coverage")
    @Operation(summary = "Анализ покрытия тестами")
    public Mono<ResponseEntity<AgentResult>> analyzeCoverage(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId) {

        log.info("Coverage analysis for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", UniversalProjectAnalyticsAgent.MODE_SINGLE)
                .input("analysisType", UniversalProjectAnalyticsAgent.COVERAGE)
                .build();

        return projectAnalyticsAgent.execute(context)
                .map(ResponseEntity::ok)
                .onErrorResume(e -> {
                    log.error("Coverage analysis failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Coverage analysis failed: " + e.getMessage())));
                });
    }

    /**
     * Анализ тестового техдолга.
     */
    @PostMapping("/project-analytics/debt")
    @Operation(summary = "Анализ тестового техдолга")
    public Mono<ResponseEntity<AgentResult>> analyzeDebt(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @Parameter(description = "Название проекта") @RequestParam(required = false) String projectName) {

        log.info("Debt analysis for project: {}", projectId);

        AgentContext context = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", UniversalProjectAnalyticsAgent.MODE_SINGLE)
                .input("analysisType", UniversalProjectAnalyticsAgent.DEBT)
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

    /**
     * Дашборд аналитики проекта.
     */
    @PostMapping("/project-analytics/dashboard")
    @Operation(summary = "Полная аналитика для дашборда проекта")
    public Mono<ResponseEntity<AgentResult>> getDashboard(
            @Parameter(description = "ID проекта") @RequestParam UUID projectId,
            @RequestBody(required = false) Map<String, Object> options) {

        log.info("Dashboard analytics for project: {}", projectId);

        AgentContext.Builder builder = AgentContext.builder()
                .input("projectId", projectId)
                .input("analysisMode", UniversalProjectAnalyticsAgent.MODE_DASHBOARD);

        if (options != null) {
            options.forEach(builder::input);
        }

        return projectAnalyticsAgent.execute(builder.build())
                .map(resp -> ResponseEntity.ok().body(resp))
                .onErrorResume(e -> {
                    log.error("Dashboard analytics failed: {}", e.getMessage());
                    return Mono.just(ResponseEntity.internalServerError()
                            .body(AgentResult.failure("Dashboard analytics failed: " + e.getMessage())));
                });
    }

    // ==================== Helper Methods ====================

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