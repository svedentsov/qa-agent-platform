package com.example.ragollama.agent.testanalysis.domain;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.testanalysis.model.TestCaseDependency;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * Агент для анализа зависимостей между тест-кейсами.
 * Определяет порядок выполнения и взаимосвязи тестов.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class TestCaseDependencyAnalyzerAgent implements ToolAgent {

    public static final String TARGET_TEST_CASE_KEY = "targetTestCase";
    public static final String RELATED_TEST_CASES_KEY = "relatedTestCases";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-case-dependency-analyzer";
    }

    @Override
    public String getDescription() {
        return "Анализирует зависимости между тест-кейсами и определяет оптимальный порядок выполнения.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(TARGET_TEST_CASE_KEY) &&
               context.payload().containsKey(RELATED_TEST_CASES_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> targetTestCase = (Map<String, Object>) context.payload().get(TARGET_TEST_CASE_KEY);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> relatedTestCases = (List<Map<String, Object>>) context.payload()
                .get(RELATED_TEST_CASES_KEY);

        String targetId = (String) targetTestCase.get("id");
        log.info("TestCaseDependencyAnalyzerAgent: анализ зависимостей для '{}' ({} связанных)",
                targetId, relatedTestCases.size());

        try {
            String targetJson = objectMapper.writeValueAsString(targetTestCase);
            String relatedJson = objectMapper.writeValueAsString(relatedTestCases);

            return promptService.renderAsync("testCaseDependencyPrompt", Map.of(
                            "targetTestCase", targetJson,
                            "relatedTestCases", relatedJson
                    ))
                    .flatMap(promptString -> llmClient.callChat(
                            new Prompt(promptString),
                            ModelCapability.BALANCED,
                            true
                    ))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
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
            return Mono.error(new ProcessingException("Ошибка подготовки данных", e));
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
