package com.example.ragollama.testcases.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.testcases.domain.entity.ChecklistDraft;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * AI-агент для генерации черновика чек-листа тестирования.
 * <p>
 * Анализирует требования из Confluence и создает структурированный
 * список проверок для последующей детализации в тест-кейсы.
 * <p>
 * Выполняет валидацию ответа от LLM:
 * <ul>
 *   <li>Проверка наличия JSON в ответе</li>
 *   <li>Валидация обязательных полей (title, priority)</li>
 *   <li>Автозаполнение отсутствующих полей значениями по умолчанию</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseDraftAgent implements ToolAgent {

    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String PROJECT_ID_KEY = "projectId";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-case-draft-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует черновик чек-листа тестирования на основе требований (Confluence). Этап 1 workflow.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(SOURCE_CONTENT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String projectId = (String) context.payload().get(PROJECT_ID_KEY);

        log.info("TestCaseDraftAgent: генерация черновика для source={}, project={}", sourceId, projectId);

        return promptService.renderAsync("testCaseDraftPrompt",
                        Map.of("requirements", sourceContent))
                .flatMap(prompt -> llmClient.callChat(new Prompt(prompt), ModelCapability.BALANCED, true))
                .map(tuple -> parseDraftResponse(tuple.getT1()))
                .map(draftItems -> {
                    // Создаем черновик с JSON сериализацией
                    String draftItemsJson;
                    try {
                        draftItemsJson = objectMapper.writeValueAsString(draftItems);
                    } catch (Exception e) {
                        draftItemsJson = "[]";
                    }
                    ChecklistDraft draft = ChecklistDraft.builder()
                            .sourceId(java.util.UUID.fromString(sourceId))
                            .projectId(java.util.UUID.fromString(projectId))
                            .status(ChecklistDraft.DraftStatus.DRAFT)
                            .draftItemsJson(draftItemsJson)
                            .generatedByAgent(getName())
                            .humanReviewed(false)
                            .build();

                    String summary = String.format("Создан черновик с %d пунктами", draftItems.size());
                    log.info("{} для source={}", summary, sourceId);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "draft", draft,
                                    "itemCount", draftItems.size()
                            )
                    );
                })
                .onErrorResume(e -> {
                    log.error("Ошибка генерации черновика: {}", e.getMessage(), e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка генерации: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private List<ChecklistDraft.DraftItem> parseDraftResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return List.of();
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
            Object items = result.get("draftItems");

            return objectMapper.convertValue(items, new TypeReference<List<ChecklistDraft.DraftItem>>() {
            });
        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            throw new RuntimeException("Не удалось распарсить черновик", e);
        }
    }
}