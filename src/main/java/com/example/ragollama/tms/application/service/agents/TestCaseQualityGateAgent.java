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
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * L4 Orchestrator Agent: Оценивает качество тестирования по критериям
 * и принимает решение о готовности релиза.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 * @see TestCaseStatisticsCollector
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-quality-gate",
        description = "Оценивает качество тестирования и принимает решение о готовности релиза",
        level = AgentLevel.L4,
        categories = {"TESTING", "QUALITY", "RELEASE"},
        requiresApproval = true
)
public class TestCaseQualityGateAgent extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseStatisticsCollector statisticsCollector;

    public TestCaseQualityGateAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            TestCaseRepository testCaseRepository,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder,
            TestCaseStatisticsCollector statisticsCollector) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
        this.statisticsCollector = statisticsCollector;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);
        String releaseVersion = (String) context.getInput("releaseVersion");
        @SuppressWarnings("unchecked")
        Map<String, Object> qualityCriteria = (Map<String, Object>) context.getInput("qualityCriteria");

        if (projectId == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "projectId is required"));
        }

        return evaluateQualityGate(projectId, releaseVersion, qualityCriteria != null ? qualityCriteria : getDefaultQualityCriteria());
    }

    private Map<String, Object> getDefaultQualityCriteria() {
        Map<String, Object> criteria = new HashMap<>();
        criteria.put("minCoveragePercentage", 80);
        criteria.put("maxCriticalDefects", 0);
        criteria.put("maxHighDefects", 3);
        criteria.put("minPassRate", 95);
        criteria.put("requiredTestTypes", List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"));
        criteria.put("minAutomatedPercentage", 60);
        return criteria;
    }

    private Mono<AgentResult> evaluateQualityGate(
            UUID projectId,
            String releaseVersion,
            Map<String, Object> qualityCriteria) {

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .flatMap(testCases -> {
                    Map<String, Object> projectStats = statisticsCollector.collectQualityGateStats(testCases);
                    String prompt = buildQualityGatePrompt(projectId, projectStats, qualityCriteria, releaseVersion);

                    return executeLlmCall(prompt)
                            .map(response -> parseQualityGateResult(response, projectId))
                            .map(qualityGate -> buildQualityGateResult(qualityGate, projectId, releaseVersion));
                });
    }

    private String buildQualityGatePrompt(
            UUID projectId,
            Map<String, Object> projectStats,
            Map<String, Object> qualityCriteria,
            String releaseVersion) {

        return """
                Ты - эксперт по контролю качества тестирования. Твоя задача - оценить готовность проекта к релизу.
                
                ## Информация о проекте:
                - ID проекта: %s
                - Версия релиза: %s
                
                ## Статистика тестирования:
                - Всего тест-кейсов: %d
                - Активных: %d
                - Черновиков: %d
                - Позитивных: %d
                - Негативных: %d
                - Граничных: %d
                - Высокого приоритета: %d
                - Автоматизированных: %d
                - Процент автоматизации: %.1f%%
                - Баланс типов: %.2f
                
                ## Критерии качества:
                %s
                
                ## Задача:
                Оцени качество тестирования и готовность к релизу. Верни JSON:
                ```json
                {
                  "passed": true,
                  "overallScore": 85,
                  "decision": "GO|NO_GO|CONDITIONAL_GO",
                  "criteriaResults": [
                    {
                      "criterion": "Название критерия",
                      "target": 80,
                      "actual": 85,
                      "passed": true
                    }
                  ],
                  "riskAssessment": {
                    "overallRisk": "LOW|MEDIUM|HIGH|CRITICAL",
                    "risks": []
                  },
                  "recommendations": [],
                  "blockers": [],
                  "criticalIssuesCount": 0
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(
                projectId,
                releaseVersion != null ? releaseVersion : "Не указана",
                projectStats.get("totalTestCases"),
                projectStats.get("activeTestCases"),
                projectStats.get("draftTestCases"),
                projectStats.get("positiveTests"),
                projectStats.get("negativeTests"),
                projectStats.get("edgeCaseTests"),
                projectStats.get("highPriorityTests"),
                projectStats.get("automatedTests"),
                projectStats.getOrDefault("automationPercentage", 0.0),
                projectStats.getOrDefault("testTypeBalance", 0.0),
                formatQualityCriteria(qualityCriteria)
        );
    }

    private String formatQualityCriteria(Map<String, Object> criteria) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Object> entry : criteria.entrySet()) {
            sb.append("- ").append(entry.getKey()).append(": ").append(entry.getValue()).append("\n");
        }
        return sb.toString();
    }

    private Map<String, Object> parseQualityGateResult(String response, UUID projectId) {
        try {
            Map<String, Object> parsed = parseToMap(response);
            parsed.put("evaluatedAt", OffsetDateTime.now().toString());
            parsed.put("projectId", projectId.toString());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse quality gate result: {}", e.getMessage());
            return Map.of("error", e.getMessage(), "passed", false);
        }
    }

    private AgentResult buildQualityGateResult(
            Map<String, Object> qualityGate,
            UUID projectId,
            String releaseVersion) {

        return resultBuilder()
                .projectId(projectId)
                .data("releaseVersion", releaseVersion)
                .data("qualityGate", qualityGate)
                .analyzedAt()
                .metric("overallScore", qualityGate.getOrDefault("overallScore", 0))
                .metric("passed", Boolean.TRUE.equals(qualityGate.get("passed")) ? 1 : 0)
                .metric("criticalIssues", qualityGate.getOrDefault("criticalIssuesCount", 0))
                .buildWithTiming();
    }
}