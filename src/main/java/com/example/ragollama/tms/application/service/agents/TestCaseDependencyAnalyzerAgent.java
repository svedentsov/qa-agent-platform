package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.domain.model.TestCaseDependency;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для анализа зависимостей между тест-кейсами.
 * Определяет порядок выполнения и взаимосвязи тестов.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        categories = {"TESTING", "DEPENDENCY_ANALYSIS"},
        requiresApproval = false
)
public class TestCaseDependencyAnalyzerAgent extends TestCaseAgent {

    public static final String TARGET_TEST_CASE_KEY = "targetTestCase";
    public static final String RELATED_TEST_CASES_KEY = "relatedTestCases";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public TestCaseDependencyAnalyzerAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        super(eventService);
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        @SuppressWarnings("unchecked")
        Map<String, Object> targetTestCase = (Map<String, Object>) context.getInput(TARGET_TEST_CASE_KEY);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> relatedTestCases = (List<Map<String, Object>>) context.getInput(RELATED_TEST_CASES_KEY);

        if (targetTestCase == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "targetTestCase is required"));
        }
        if (relatedTestCases == null || relatedTestCases.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(), "relatedTestCases is required"));
        }

        String targetId = (String) targetTestCase.get("id");
        log.info("TestCaseDependencyAnalyzerAgent: анализ зависимостей для '{}' ({} связанных)",
                targetId, relatedTestCases.size());

        try {
            String targetJson = objectMapper.writeValueAsString(targetTestCase);
            String relatedJson = objectMapper.writeValueAsString(relatedTestCases);

            return llmClient.callWithTemplateForJson("test-case-dependency", Map.of(
                            "targetTestCase", targetJson,
                            "relatedTestCases", relatedJson
                    ), ModelCapability.BALANCED)
                    .map(this::parseLlmResponse)
                    .map(dependencyResult -> {
                        int totalDeps = dependencyResult.dependsOn().size() + dependencyResult.blocks().size();
                        log.info("TestCaseDependencyAnalyzerAgent: найдено {} зависимостей", totalDeps);

                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                String.format("Найдено %d зависимостей (dependsOn: %d, blocks: %d)",
                                        totalDeps,
                                        dependencyResult.dependsOn().size(),
                                        dependencyResult.blocks().size()),
                                Map.of(
                                        "dependencies", dependencyResult,
                                        "dependsOnCount", dependencyResult.dependsOn().size(),
                                        "blocksCount", dependencyResult.blocks().size(),
                                        "executionOrder", dependencyResult.executionOrder()
                                )
                        );
                    });

        } catch (JsonProcessingException e) {
            log.error("TestCaseDependencyAnalyzerAgent: ошибка сериализации", e);
            return Mono.just(AgentResult.failure(getAgentName(), "Ошибка подготовки данных: " + e.getMessage()));
        }
    }

    private TestCaseDependency parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new ProcessingException("LLM вернула пустой JSON-блок");
            }
            return objectMapper.readValue(cleanedJson, TestCaseDependency.class);
        } catch (JsonProcessingException e) {
            log.error("TestCaseDependencyAnalyzerAgent: ошибка парсинга: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON", e);
        }
    }
}
