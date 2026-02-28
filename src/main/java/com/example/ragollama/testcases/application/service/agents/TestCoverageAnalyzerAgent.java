package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseProject;
import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestType;
import com.example.ragollama.testcases.domain.repository.TestCaseProjectRepository;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent: Анализирует покрытие тестами по требованиям, коду и рискам.
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-coverage-analyzer",
        description = "Анализирует покрытие тестами и выявляет пробелы",
        level = AgentLevel.L3,
        categories = {"TESTING", "ANALYSIS", "QUALITY"},
        requiresApproval = false
)
public class TestCoverageAnalyzerAgent extends TestCaseAgent {

    private final ChatClient chatClient;
    private final TestCaseRepository testCaseRepository;
    private final TestCaseProjectRepository projectRepository;
    private final ObjectMapper objectMapper;

    public TestCoverageAnalyzerAgent(
            AgentCollaborationEventService eventService,
            ChatClient.Builder chatClientBuilder,
            TestCaseRepository testCaseRepository,
            TestCaseProjectRepository projectRepository,
            ObjectMapper objectMapper) {
        super(eventService);
        this.chatClient = chatClientBuilder.build();
        this.testCaseRepository = testCaseRepository;
        this.projectRepository = projectRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);

        if (projectId != null) {
            return analyzeProjectCoverage(projectId, context);
        } else {
            return analyzeGlobalCoverage(context);
        }
    }

    private Mono<AgentResult> analyzeProjectCoverage(UUID projectId, AgentContext context) {
        return projectRepository.findById(projectId)
                .flatMap(project ->
                        testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                                .collectList()
                                .flatMap(testCases -> performCoverageAnalysis(project, testCases, context))
                )
                .switchIfEmpty(Mono.just(AgentResult.failure(getAgentName(),
                        "Project not found: " + projectId)));
    }

    private Mono<AgentResult> analyzeGlobalCoverage(AgentContext context) {
        return projectRepository.findAll()
                .collectList()
                .flatMap(projects ->
                        testCaseRepository.findAll()
                                .collectList()
                                .flatMap(testCases -> performGlobalCoverageAnalysis(projects, testCases, context))
                );
    }

    private Mono<AgentResult> performCoverageAnalysis(
            TestCaseProject project,
            List<TestCase> testCases,
            AgentContext context) {

        Map<String, Object> stats = collectCoverageStats(testCases);
        String prompt = buildCoverageAnalysisPrompt(project, testCases, stats);

        return Mono.fromCallable(() -> chatClient.prompt()
                        .user(prompt)
                        .call()
                        .content())
                .map(response -> parseCoverageAnalysis(response, project.getId()))
                .map(analysis -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("projectId", project.getId());
                    data.put("projectName", project.getName());
                    data.put("statistics", stats);
                    data.put("coverageAnalysis", analysis);

                    Map<String, Object> metrics = new HashMap<>();
                    metrics.put("overallCoverage", analysis.getOrDefault("overallCoverage", 0));
                    metrics.put("gapsCount", analysis.getOrDefault("gapsCount", 0));

                    return success(data, metrics);
                });
    }

    private Mono<AgentResult> performGlobalCoverageAnalysis(
            List<TestCaseProject> projects,
            List<TestCase> testCases,
            AgentContext context) {

        Map<String, Object> stats = collectCoverageStats(testCases);
        String prompt = buildGlobalCoveragePrompt(projects, testCases, stats);

        return Mono.fromCallable(() -> chatClient.prompt()
                        .user(prompt)
                        .call()
                        .content())
                .map(this::parseGlobalCoverageAnalysis)
                .map(analysis -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("totalProjects", projects.size());
                    data.put("totalTestCases", testCases.size());
                    data.put("statistics", stats);
                    data.put("coverageAnalysis", analysis);

                    return success(data);
                });
    }

    private Map<String, Object> collectCoverageStats(List<TestCase> testCases) {
        Map<String, Object> stats = new HashMap<>();

        stats.put("totalTestCases", testCases.size());
        stats.put("positiveTests", testCases.stream().filter(t -> t.getType() == TestType.POSITIVE).count());
        stats.put("negativeTests", testCases.stream().filter(t -> t.getType() == TestType.NEGATIVE).count());
        stats.put("edgeCaseTests", testCases.stream().filter(t -> t.getType() == TestType.EDGE_CASE).count());
        stats.put("securityTests", testCases.stream().filter(t -> t.getType() == TestType.SECURITY).count());
        stats.put("performanceTests", testCases.stream().filter(t -> t.getType() == TestType.PERFORMANCE).count());
        stats.put("automatedTests", testCases.stream().filter(TestCase::isAutomated).count());
        stats.put("highPriorityTests", testCases.stream().filter(t -> t.getPriority() == Priority.HIGH).count());

        return stats;
    }

    private String buildCoverageAnalysisPrompt(
            TestCaseProject project,
            List<TestCase> testCases,
            Map<String, Object> stats) {

        String testCasesSummary = testCases.stream()
                .limit(30)
                .map(tc -> String.format("- %s [%s]", tc.getTitle(), tc.getType()))
                .collect(Collectors.joining("\n"));

        return """
                Ты - эксперт по тестированию ПО. Твоя задача - проанализировать покрытие тестами.
                
                ## Проект: %s
                ## Статистика:
                - Всего тест-кейсов: %d
                - Позитивных: %d
                - Негативных: %d
                - Граничных: %d
                - Security: %d
                - Performance: %d
                - Автоматизированных: %d
                - Высокого приоритета: %d
                
                ## Примеры тест-кейсов:
                %s
                
                ## Задача:
                Проанализируй покрытие и верни JSON:
                ```json
                {
                  "overallCoverage": 75,
                  "coverageByType": {
                    "positive": 90,
                    "negative": 60,
                    "edgeCase": 40,
                    "security": 30
                  },
                  "gaps": [
                    {
                      "area": "Область",
                      "severity": "HIGH|MEDIUM|LOW",
                      "description": "Описание пробела",
                      "recommendation": "Рекомендация"
                    }
                  ],
                  "gapsCount": 5,
                  "recommendations": ["Рекомендации"],
                  "riskAreas": ["Зоны риска"]
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(
                project.getName(),
                stats.get("totalTestCases"),
                stats.get("positiveTests"),
                stats.get("negativeTests"),
                stats.get("edgeCaseTests"),
                stats.get("securityTests"),
                stats.get("performanceTests"),
                stats.get("automatedTests"),
                stats.get("highPriorityTests"),
                testCasesSummary
        );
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

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseCoverageAnalysis(String response, UUID projectId) {
        try {
            String jsonContent = extractJson(response);
            Map<String, Object> parsed = objectMapper.readValue(jsonContent, Map.class);
            parsed.put("analyzedAt", OffsetDateTime.now().toString());
            parsed.put("projectId", projectId.toString());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse coverage analysis: {}", e.getMessage());
            return Map.of("error", e.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseGlobalCoverageAnalysis(String response) {
        try {
            String jsonContent = extractJson(response);
            Map<String, Object> parsed = objectMapper.readValue(jsonContent, Map.class);
            parsed.put("analyzedAt", OffsetDateTime.now().toString());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse global coverage analysis: {}", e.getMessage());
            return Map.of("error", e.getMessage());
        }
    }

    private String extractJson(String response) {
        int start = response.indexOf("```json");
        if (start >= 0) {
            start += 7;
            int end = response.indexOf("```", start);
            if (end > start) {
                return response.substring(start, end).trim();
            }
        }
        int braceStart = response.indexOf("{");
        int braceEnd = response.lastIndexOf("}");
        if (braceStart >= 0 && braceEnd > braceStart) {
            return response.substring(braceStart, braceEnd + 1);
        }
        return response;
    }
}