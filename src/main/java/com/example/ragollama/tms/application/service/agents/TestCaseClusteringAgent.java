package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent: Группирует тест-кейсы по семантической схожести.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * Использует AgentPromptBuilder для построения промптов
 * и AgentResultBuilder для формирования результатов.
 * 
 * @see AbstractLlmAgent
 * @see AgentPromptBuilder
 * @see UnifiedLlmClient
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
public class TestCaseClusteringAgent extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;
    private final AgentPromptBuilder promptBuilder;

    public TestCaseClusteringAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            TestCaseRepository testCaseRepository,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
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
            return clusterProjectTestCases(projectId);
        } else {
            return clusterAllTestCases();
        }
    }

    private Mono<AgentResult> clusterProjectTestCases(UUID projectId) {
        return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(projectId)
                .collectList()
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "No test cases found for project: " + projectId));
                    }
                    return performClustering(testCases);
                });
    }

    private Mono<AgentResult> clusterAllTestCases() {
        return testCaseRepository.findAll()
                .collectList()
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(AgentResult.failure(getAgentName(),
                                "No test cases found"));
                    }
                    return performClustering(testCases);
                });
    }

    private Mono<AgentResult> performClustering(List<TestCase> testCases) {
        // Используем AgentPromptBuilder для построения промпта
        String testCasesSummary = buildTestCasesSummary(testCases);
        String prompt = promptBuilder.buildClusteringPrompt(testCasesSummary);

        return executeLlmCall(prompt)
                .map(response -> parseClusteringResult(response, testCases))
                .map(clustering -> resultBuilder()
                        .data("totalTestCases", testCases.size())
                        .data("clusters", clustering.get("clusters"))
                        .data("clusterCount", clustering.get("clusterCount"))
                        .data("outliers", clustering.get("outliers"))
                        .data("recommendations", clustering.getOrDefault("recommendations", List.of()))
                        .analyzedAt()
                        .metric("clusterCount", clustering.getOrDefault("clusterCount", 0))
                        .metric("avgClusterSize", clustering.getOrDefault("avgClusterSize", 0))
                        .buildWithTiming());
    }

    /**
     * Строит сводку тест-кейсов для промпта.
     */
    private String buildTestCasesSummary(List<TestCase> testCases) {
        return testCases.stream()
                .limit(50)
                .map(tc -> String.format("- ID: %s | %s [%s] (%s)",
                        tc.getId(), tc.getTitle(), tc.getType(), tc.getPriority()))
                .collect(Collectors.joining("\n"));
    }

    private Map<String, Object> parseClusteringResult(String response, List<TestCase> testCases) {
        try {
            Map<String, Object> parsed = parseToMap(response);
            parsed.put("totalAnalyzed", testCases.size());
            return parsed;
        } catch (Exception e) {
            log.error("Failed to parse clustering result: {}", e.getMessage());
            return Map.of("error", e.getMessage(), "clusters", new ArrayList<>());
        }
    }
}