package com.example.ragollama.agent.testanalysis.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.testanalysis.model.TestCase;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Улучшенный агент для генерации тест-кейсов.
 * Поддерживает генерацию различных типов тестов: positive, negative, edge case.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.TESTING, tags = {"test-case", "generation", "qa"})
@RequiredArgsConstructor
public class TestCaseGeneratorAgent implements ToolAgent {

    public static final String REQUIREMENTS_KEY = "requirementsText";
    public static final String TEST_TYPES_KEY = "testTypes";
    public static final String COUNT_KEY = "count";
    public static final String CONTEXT_KEY = "additionalContext";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-case-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует структурированные тест-кейсы на основе требований. Поддерживает различные типы: positive, negative, edge case.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(REQUIREMENTS_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String requirementsText = (String) context.payload().get(REQUIREMENTS_KEY);

        @SuppressWarnings("unchecked")
        List<String> testTypes = (List<String>) context.payload().getOrDefault(
                TEST_TYPES_KEY, List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"));

        int count = ((Number) context.payload().getOrDefault(COUNT_KEY, 5)).intValue();
        String additionalContext = (String) context.payload().getOrDefault(CONTEXT_KEY, "");

        log.info("TestCaseGeneratorAgent: генерация {} тест-кейсов типов {} для требований.",
                count, testTypes);

        Map<String, Object> promptParams = Map.of(
                "requirements", requirementsText,
                "testTypes", String.join(", ", testTypes),
                "count", count,
                "additionalContext", additionalContext
        );

        return promptService.renderAsync("testCaseGenerationPrompt", promptParams)
                .flatMap(promptString -> llmClient.callChat(
                        new Prompt(promptString),
                        ModelCapability.BALANCED,
                        true
                ))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(testCases -> {
                    // Подсчет по типам
                    long positiveCount = testCases.stream()
                            .filter(tc -> "POSITIVE".equalsIgnoreCase(tc.type())).count();
                    long negativeCount = testCases.stream()
                            .filter(tc -> "NEGATIVE".equalsIgnoreCase(tc.type())).count();
                    long edgeCount = testCases.stream()
                            .filter(tc -> "EDGE_CASE".equalsIgnoreCase(tc.type())).count();

                    String summary = String.format(
                            "Создано %d тест-кейсов: %d positive, %d negative, %d edge case",
                            testCases.size(), positiveCount, negativeCount, edgeCount);

                    log.info(summary);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCases", testCases,
                                    "count", testCases.size(),
                                    "positiveCount", positiveCount,
                                    "negativeCount", negativeCount,
                                    "edgeCaseCount", edgeCount
                            )
                    );
                })
                .onErrorResume(e -> {
                    log.error("TestCaseGeneratorAgent: ошибка генерации", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка генерации тест-кейсов: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private List<TestCase> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", jsonResponse);
                return Collections.emptyList();
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для TestCase: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для TestCase.", e);
        }
    }
}
