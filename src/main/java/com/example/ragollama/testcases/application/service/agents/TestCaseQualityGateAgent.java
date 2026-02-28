package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestCaseStatus;
import com.example.ragollama.testcases.domain.model.TestType;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * L4 Orchestrator Agent: Оценивает качество тестирования по критериям
 * и принимает решение о готовности релиза.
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
public class TestCaseQualityGateAgent extends TestCaseAgent {

    private final ChatClient chatClient;
    private final TestCaseRepository testCaseRepository;
    private final ObjectMapper objectMapper;

    public TestCaseQualityGateAgent(
            AgentCollaborationEventService eventService,
            ChatClient.Builder chatClientBuilder,
            TestCaseRepository testCaseRepository,
            ObjectMapper objectMapper) {
        super(eventService);
        this.chatClient = chatClientBuilder.build();
        this.testCaseRepository = testCaseRepository;
        this.objectMapper = objectMapper;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);
        String releaseVersion = (String) context.getInput("releaseVersion");
        Map<String, Object> qualityCriteria = extractQualityCriteria(context);

        if (projectId == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "projectId is required"));
        }

        return evaluateQualityGate(projectId, releaseVersion, qualityCriteria, context);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractQualityCriteria(AgentContext context) {
        Object criteria = context.getInput("qualityCriteria");
        if (criteria instanceof Map) {
            return (Map<String, Object>) criteria;
        }
        return getDefaultQualityCriteria();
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
            Map<String, Object> qualityCriteria,
            AgentContext context) {

        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .flatMap(testCases -> {
                    Map<String, Object> projectStats = collectProjectStats(testCases);
                    String prompt = buildQualityGatePrompt(projectId, testCases, projectStats,
                            qualityCriteria, releaseVersion);

                    return Mono.fromCallable(() -> chatClient.prompt()
                                    .user(prompt)
                                    .call()
                                    .content())
                            .map(response -> parseQualityGateResult(response, projectId));
                })
                .map(qualityGate -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("projectId", projectId);
                    data.put("releaseVersion", releaseVersion);
                    data.put("qualityGate", qualityGate);

                    Map<String, Object> metrics = new HashMap<>();
                    metrics.put("overallScore", qualityGate.getOrDefault("overallScore", 0));
                    metrics.put("passed", qualityGate.getOrDefault("passed", false));
                    metrics.put("criticalIssues", qualityGate.getOrDefault("criticalIssuesCount", 0));

                    return success(data, metrics);
                });
    }

    private Map<String, Object> collectProjectStats(List<TestCase> testCases) {
        Map<String, Object> stats = new HashMap<>();

        stats.put("totalTestCases", testCases.size());
        stats.put("activeTestCases", testCases.stream()
                .filter(t -> t.getStatus() == TestCaseStatus.ACTIVE).count());
        stats.put("draftTestCases", testCases.stream()
                .filter(t -> t.getStatus() == TestCaseStatus.DRAFT).count());
        stats.put("positiveTests", testCases.stream()
                .filter(t -> t.getType() == TestType.POSITIVE).count());
        stats.put("negativeTests", testCases.stream()
                .filter(t -> t.getType() == TestType.NEGATIVE).count());
        stats.put("edgeCaseTests", testCases.stream()
                .filter(t -> t.getType() == TestType.EDGE_CASE).count());
        stats.put("highPriorityTests", testCases.stream()
                .filter(t -> t.getPriority() == Priority.HIGH).count());

        return stats;
    }

    private String buildQualityGatePrompt(
            UUID projectId,
            List<TestCase> testCases,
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

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseQualityGateResult(String response, UUID projectId) {
        try {
            String jsonContent = extractJson(response);
            Map<String, Object> parsed = objectMapper.readValue(jsonContent, Map.class);
            parsed.put("evaluatedAt", OffsetDateTime.now().toString());
            parsed.put("projectId", projectId.toString());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse quality gate result: {}", e.getMessage());
            return Map.of("error", e.getMessage(), "passed", false);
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