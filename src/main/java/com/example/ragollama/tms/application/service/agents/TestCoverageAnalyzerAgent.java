package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.application.service.statistics.TestCaseStatisticsCollector;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.entity.TestCaseProject;
import com.example.ragollama.tms.domain.repository.TestCaseProjectRepository;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent: Анализирует покрытие тестами по требованиям, коду и рискам.
 * <p>
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * Использует AgentPromptBuilder и AgentResultBuilder.
 *
 * @see AbstractLlmAgent
 * @see TestCaseStatisticsCollector
 * @see AgentPromptBuilder
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-coverage-analyzer",
        description = "Анализирует покрытие тестами и выявляет пробелы",
        level = AgentLevel.L3,
        categories = {"TESTING", "ANALYSIS", "QUALITY"},
        requiresApproval = false)
public class TestCoverageAnalyzerAgent extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseProjectRepository projectRepository;
    private final TestCaseStatisticsCollector statisticsCollector;
    private final AgentPromptBuilder promptBuilder;

    public TestCoverageAnalyzerAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            TestCaseRepository testCaseRepository,
            TestCaseProjectRepository projectRepository,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            TestCaseStatisticsCollector statisticsCollector,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
        this.projectRepository = projectRepository;
        this.statisticsCollector = statisticsCollector;
        this.promptBuilder = promptBuilder;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);

        if (projectId != null) {
            return analyzeProjectCoverage(projectId);
        } else {
            return analyzeGlobalCoverage();
        }
    }

    private Mono<AgentResult> analyzeProjectCoverage(UUID projectId) {
        return projectRepository.findById(projectId)
                .flatMap(project ->
                        testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                                .collectList()
                                .flatMap(testCases -> performCoverageAnalysis(project, testCases))
                )
                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                        "Project not found: " + projectId)));
    }

    private Mono<AgentResult> analyzeGlobalCoverage() {
        return projectRepository.findAll()
                .collectList()
                .flatMap(projects ->
                        testCaseRepository.findAll()
                                .collectList()
                                .flatMap(testCases -> performGlobalCoverageAnalysis(projects, testCases))
                );
    }

    private Mono<AgentResult> performCoverageAnalysis(
            TestCaseProject project,
            List<TestCase> testCases) {

        // Используем унифицированный сборщик статистики
        Map<String, Object> stats = statisticsCollector.collectCoverageStats(testCases);
        String prompt = buildCoverageAnalysisPrompt(project, testCases, stats);

        return executeLlmCall(prompt)
                .map(response -> parseCoverageAnalysis(response, project.getId()))
                .map(analysis -> resultBuilder()
                        .projectId(project.getId())
                        .data("projectName", project.getName())
                        .data("statistics", stats)
                        .data("coverageAnalysis", analysis)
                        .analyzedAt()
                        .metric("overallCoverage", analysis.getOrDefault("overallCoverage", 0))
                        .metric("gapsCount", analysis.getOrDefault("gapsCount", 0))
                        .buildWithTiming());
    }

    private Mono<AgentResult> performGlobalCoverageAnalysis(
            List<TestCaseProject> projects,
            List<TestCase> testCases) {

        Map<String, Object> stats = statisticsCollector.collectCoverageStats(testCases);
        String prompt = buildGlobalCoveragePrompt(projects, testCases, stats);

        return executeLlmCall(prompt)
                .map(this::parseGlobalCoverageAnalysis)
                .map(analysis -> resultBuilder()
                        .data("totalProjects", projects.size())
                        .data("totalTestCases", testCases.size())
                        .data("statistics", stats)
                        .data("coverageAnalysis", analysis)
                        .analyzedAt()
                        .buildWithTiming());
    }

    private String buildCoverageAnalysisPrompt(
            TestCaseProject project,
            List<TestCase> testCases,
            Map<String, Object> stats) {

        String testCasesSummary = testCases.stream()
                .limit(30)
                .map(tc -> String.format("- %s [%s]", tc.getTitle(), tc.getType()))
                .collect(Collectors.joining("\n"));

        return promptBuilder.buildCoverageAnalysisPrompt(
                project.getName(),
                stats,
                testCasesSummary);
    }

    private String buildGlobalCoveragePrompt(
            List<TestCaseProject> projects,
            List<TestCase> testCases,
            Map<String, Object> stats) {

        return """
                Ты - эксперт по тестированию ПО. Твоя задача - проанализировать глобальное покрытие тестами.
                
                ## Всего проектов: %d
                ## Всего тест-кейсов: %d
                ## Статистика:
                - Позитивных: %d
                - Негативных: %d
                - Граничных: %d
                - Автоматизированных: %d
                
                ## Задача:
                Проанализируй покрытие и верни JSON:
                ```json
                {
                  "overallCoverage": 75,
                  "coverageByProject": [],
                  "globalGaps": [],
                  "recommendations": []
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(
                projects.size(),
                stats.get("totalTestCases"),
                stats.get("positiveTests"),
                stats.get("negativeTests"),
                stats.get("edgeCaseTests"),
                stats.get("automatedTests")
        );
    }

    private Map<String, Object> parseCoverageAnalysis(String response, UUID projectId) {
        try {
            Map<String, Object> parsed = parseToMap(response);
            parsed.put("analyzedAt", OffsetDateTime.now().toString());
            parsed.put("projectId", projectId.toString());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse coverage analysis: {}", e.getMessage());
            return Map.of("error", e.getMessage());
        }
    }

    private Map<String, Object> parseGlobalCoverageAnalysis(String response) {
        try {
            Map<String, Object> parsed = parseToMap(response);
            parsed.put("analyzedAt", OffsetDateTime.now().toString());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse global coverage analysis: {}", e.getMessage());
            return Map.of("error", e.getMessage());
        }
    }
}