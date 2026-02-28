package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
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
 * L3 Specialist Agent: Группирует тест-кейсы по семантической схожести.
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-case-clustering",
        description = "Группирует тест-кейсы по семантической схожести",
        level = AgentLevel.L3,
        categories = {"TESTING", "ANALYSIS", "CLUSTERING"},
        requiresApproval = false
)
public class TestCaseClusteringAgent extends TestCaseAgent {

    private final ChatClient chatClient;
    private final TestCaseRepository testCaseRepository;
    private final ObjectMapper objectMapper;

    public TestCaseClusteringAgent(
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

        if (projectId != null) {
            return clusterProjectTestCases(projectId, context);
        } else {
            return clusterAllTestCases(context);
        }
    }

    private Mono<AgentResult> clusterProjectTestCases(UUID projectId, AgentContext context) {
        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "No test cases found for project: " + projectId));
                    }
                    return performClustering(testCases, context);
                });
    }

    private Mono<AgentResult> clusterAllTestCases(AgentContext context) {
        return testCaseRepository.findAll()
                .collectList()
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "No test cases found"));
                    }
                    return performClustering(testCases, context);
                });
    }

    private Mono<AgentResult> performClustering(List<TestCase> testCases, AgentContext context) {
        String prompt = buildClusteringPrompt(testCases);

        return Mono.fromCallable(() -> chatClient.prompt()
                        .user(prompt)
                        .call()
                        .content())
                .map(response -> parseClusteringResult(response, testCases))
                .map(clustering -> {
                    Map<String, Object> data = new LinkedHashMap<>();
                    data.put("totalTestCases", testCases.size());
                    data.put("clusters", clustering.get("clusters"));
                    data.put("clusterCount", clustering.get("clusterCount"));
                    data.put("outliers", clustering.get("outliers"));

                    Map<String, Object> metrics = new HashMap<>();
                    metrics.put("clusterCount", clustering.getOrDefault("clusterCount", 0));
                    metrics.put("avgClusterSize", clustering.getOrDefault("avgClusterSize", 0));

                    return success(data, metrics);
                });
    }

    private String buildClusteringPrompt(List<TestCase> testCases) {
        String testCasesSummary = testCases.stream()
                .limit(50)
                .map(tc -> String.format("- ID: %s | %s [%s] (%s)",
                        tc.getId(), tc.getTitle(), tc.getType(), tc.getPriority()))
                .collect(Collectors.joining("\n"));

        return """
                Ты - эксперт по тестированию ПО. Твоя задача - сгруппировать тест-кейсы по семантической схожести.
                
                ## Тест-кейсы:
                %s
                
                ## Задача:
                Сгруппируй тест-кейсы в кластеры по функциональным областям и типам тестирования.
                Верни JSON:
                ```json
                {
                  "clusters": [
                    {
                      "name": "Название кластера",
                      "description": "Описание кластера",
                      "testCaseIds": ["id1", "id2"],
                      "commonTheme": "Общая тема",
                      "testTypes": ["POSITIVE", "NEGATIVE"],
                      "priority": "HIGH|MEDIUM|LOW"
                    }
                  ],
                  "clusterCount": 5,
                  "outliers": ["id1"],
                  "avgClusterSize": 10,
                  "recommendations": ["Рекомендации по оптимизации"]
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(testCasesSummary);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseClusteringResult(String response, List<TestCase> testCases) {
        try {
            String jsonContent = extractJson(response);
            Map<String, Object> parsed = objectMapper.readValue(jsonContent, Map.class);
            parsed.put("analyzedAt", OffsetDateTime.now().toString());
            parsed.put("totalAnalyzed", testCases.size());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse clustering result: {}", e.getMessage());
            return Map.of("error", e.getMessage(), "clusters", new ArrayList<>());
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