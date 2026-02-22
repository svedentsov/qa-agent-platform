package com.example.ragollama.agent.testanalysis.domain;

import com.example.ragollama.agent.AgentCategory;
import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.agent.testanalysis.model.SmartTagsResult;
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
import reactor.util.function.Tuple2;

import java.util.List;
import java.util.Map;

/**
 * Агент для умного тегирования тест-кейсов.
 * Автоматически определяет релевантные теги на основе содержания.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.TESTING, tags = {"tagging", "test-cases", "categorization", "auto-tagging"})
@RequiredArgsConstructor
public class TestCaseSmartTaggerAgent implements ToolAgent {

    public static final String TEST_CASE_KEY = "testCase";
    public static final String EXISTING_TAGS_KEY = "existingTags";
    public static final String PROJECT_CONTEXT_KEY = "projectContext";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-case-smart-tagger";
    }

    @Override
    public String getDescription() {
        return "Автоматически определяет релевантные теги для тест-кейса на основе его содержания и контекста проекта.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(TEST_CASE_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> testCase = (Map<String, Object>) context.payload().get(TEST_CASE_KEY);

        @SuppressWarnings("unchecked")
        List<String> existingTags = (List<String>) context.payload().getOrDefault(EXISTING_TAGS_KEY, List.of());

        String projectContext = (String) context.payload().getOrDefault(PROJECT_CONTEXT_KEY, "");

        String testCaseId = (String) testCase.get("id");
        log.info("TestCaseSmartTaggerAgent: тегирование '{}'", testCaseId);

        try {
            String testCaseJson = objectMapper.writeValueAsString(testCase);
            String existingTagsJson = objectMapper.writeValueAsString(existingTags);

            return promptService.renderAsync("testCaseSmartTaggerPrompt", Map.of(
                            "testCase", testCaseJson,
                            "existingTags", existingTagsJson,
                            "projectContext", projectContext
                    ))
                    .flatMap(promptString -> llmClient.callChat(
                            new Prompt(promptString),
                            ModelCapability.FAST_RELIABLE,
                            true
                    ))
                    .map(tuple -> {
                        Tuple2<String, org.springframework.ai.chat.prompt.Prompt> typedTuple = tuple;
                        return parseLlmResponse(typedTuple.getT1());
                    })
                    .map(tagsResult -> {
                        log.info("TestCaseSmartTaggerAgent: предложено {} тегов для '{}'",
                                tagsResult.suggestedTags().size(), testCaseId);

                        return new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                String.format("Предложено %d тегов (удалить: %d)",
                                        tagsResult.suggestedTags().size(),
                                        tagsResult.tagsToRemove().size()),
                                Map.of(
                                        "smartTags", tagsResult,
                                        "suggestedCount", tagsResult.suggestedTags().size(),
                                        "suggestedTags", tagsResult.suggestedTags().stream()
                                                .map(SmartTagsResult.TagSuggestion::tag)
                                                .toList()
                                )
                        );
                    });

        } catch (JsonProcessingException e) {
            log.error("TestCaseSmartTaggerAgent: ошибка сериализации", e);
            return Mono.error(new ProcessingException("Ошибка подготовки данных", e));
        }
    }

    private SmartTagsResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new ProcessingException("LLM вернула пустой JSON-блок");
            }
            return objectMapper.readValue(cleanedJson, SmartTagsResult.class);
        } catch (JsonProcessingException e) {
            log.error("TestCaseSmartTaggerAgent: ошибка парсинга: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON", e);
        }
    }
}
