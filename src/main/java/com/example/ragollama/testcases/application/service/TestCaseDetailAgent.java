package com.example.ragollama.testcases.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * AI-агент для детализации черновика в полноценные тест-кейсы.
 * <p>
 * Преобразует каждый пункт чек-листа в детальный тест-кейс
 * с шагами, предусловиями и ожидаемыми результатами.
 * <p>
 * Особенности:
 * <ul>
 *   <li>Последовательная обработка каждого пункта черновика</li>
 *   <li>Продолжение работы при ошибке отдельного пункта</li>
 *   <li>Валидация обязательных полей тест-кейса</li>
 *   <li>Нормализация типов и приоритетов</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseDetailAgent implements ToolAgent {

    public static final String DRAFT_ITEMS_KEY = "draftItems";
    public static final String SOURCE_CONTENT_KEY = "sourceContent";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String SOURCE_ID_KEY = "sourceId";
    public static final String DRAFT_ID_KEY = "draftId";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-case-detail-generator";
    }

    @Override
    public String getDescription() {
        return "Превращает черновик чек-листа в детальные тест-кейсы. Этап 2 workflow.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DRAFT_ITEMS_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> draftItems = (List<Map<String, Object>>) context.payload().get(DRAFT_ITEMS_KEY);
        String sourceContent = (String) context.payload().get(SOURCE_CONTENT_KEY);
        String projectId = (String) context.payload().get(PROJECT_ID_KEY);
        String sourceId = (String) context.payload().get(SOURCE_ID_KEY);
        String draftId = (String) context.payload().get(DRAFT_ID_KEY);

        log.info("TestCaseDetailAgent: детализация {} пунктов черновика {}", draftItems.size(), draftId);

        // Генерируем тест-кейс для каждого пункта черновика
        return generateTestCasesForItems(draftItems, sourceContent, projectId, sourceId, draftId)
                .map(testCases -> {
                    String summary = String.format("Создано %d тест-кейсов", testCases.size());
                    log.info("{} из черновика {}", summary, draftId);

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCases", testCases,
                                    "count", testCases.size()
                            )
                    );
                })
                .onErrorResume(e -> {
                    log.error("Ошибка детализации тест-кейсов: {}", e.getMessage(), e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка детализации: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    private Mono<List<TestCase>> generateTestCasesForItems(
            List<Map<String, Object>> items, String sourceContent,
            String projectId, String sourceId, String draftId) {

        // Последовательно генерируем тест-кейсы для каждого пункта
        return Mono.fromCallable(() -> {
            List<TestCase> testCases = new java.util.ArrayList<>();

            for (Map<String, Object> item : items) {
                String itemTitle = (String) item.get("title");
                String itemDesc = (String) item.get("description");
                String priority = (String) item.getOrDefault("priority", "MEDIUM");

                try {
                    TestCase testCase = generateSingleTestCase(
                            itemTitle, itemDesc, sourceContent,
                            projectId, sourceId, draftId, priority
                    );
                    testCases.add(testCase);
                } catch (Exception e) {
                    log.error("Ошибка генерации тест-кейса для '{}': {}", itemTitle, e.getMessage());
                    // Продолжаем с другими пунктами
                }
            }

            return testCases;
        }).flatMap(Mono::just);
    }

    private TestCase generateSingleTestCase(String itemTitle, String itemDesc, String sourceContent,
                                            String projectId, String sourceId, String draftId, String priority) throws Exception {
        // Рендерим промпт
        String promptText = promptService.render("testCaseDetailPrompt", Map.of(
                "checklist_item", itemTitle + ": " + itemDesc,
                "feature_description", sourceContent,
                "context", "Создано из чек-листа"
        ));

        // Вызываем LLM
        var result = llmClient.callChat(new Prompt(promptText), ModelCapability.BALANCED, true).block();
        if (result == null) {
            throw new RuntimeException("LLM вернул пустой ответ");
        }

        String jsonResponse = result.getT1();
        Map<String, Object> tcData = parseAndValidateTestCaseResponse(jsonResponse);

        // Определяем тип
        TestCase.TestType type = parseTestType((String) tcData.get("type"));

        // Определяем приоритет
        TestCase.Priority testPriority = parsePriority(priority);

        @SuppressWarnings("unchecked")
        List<String> steps = (List<String>) tcData.getOrDefault("steps", List.of());

        @SuppressWarnings("unchecked")
        List<String> preconditions = (List<String>) tcData.getOrDefault("preconditions", List.of());

        @SuppressWarnings("unchecked")
        Map<String, Object> testData = (Map<String, Object>) tcData.get("testData");

        // Сериализация JSON полей
        String stepsJson;
        String testDataJson;
        String tagsJson = "[]";
        try {
            stepsJson = objectMapper.writeValueAsString(steps);
            testDataJson = objectMapper.writeValueAsString(testData);
        } catch (Exception e) {
            throw new RuntimeException("Ошибка сериализации JSON полей", e);
        }

        return TestCase.builder()
                .projectId(UUID.fromString(projectId))
                .sourceId(UUID.fromString(sourceId))
                .checklistDraftId(UUID.fromString(draftId))
                .title((String) tcData.get("title"))
                .description(itemDesc)
                .type(type)
                .priority(testPriority)
                .status(TestCase.TestCaseStatus.DRAFT)
                .preconditions(String.join("\n", preconditions))
                .stepsJson(stepsJson)
                .expectedResult((String) tcData.get("expectedResult"))
                .testDataJson(testDataJson)
                .tagsJson(tagsJson)
                .automated(false)
                .createdBy("test-case-detail-agent")
                .build();
    }

    private Map<String, Object> parseAndValidateTestCaseResponse(String jsonResponse) {
        if (jsonResponse == null || jsonResponse.trim().isEmpty()) {
            log.error("Пустой ответ от LLM");
            throw new IllegalArgumentException("Пустой ответ от LLM");
        }

        try {
            // Извлекаем JSON блок из ответа
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.error("Не удалось извлечь JSON из ответа LLM. Ответ: {}",
                        jsonResponse.substring(0, Math.min(200, jsonResponse.length())));
                throw new IllegalArgumentException("Не найден JSON блок в ответе LLM");
            }

            // Валидируем JSON структуру
            @SuppressWarnings("unchecked")
            Map<String, Object> result = objectMapper.readValue(cleanedJson, Map.class);

            // Проверяем обязательные поля
            validateRequiredField(result, "title", cleanedJson);
            validateRequiredField(result, "steps", cleanedJson);
            validateRequiredField(result, "expectedResult", cleanedJson);

            // Валидируем steps
            @SuppressWarnings("unchecked")
            List<String> steps = (List<String>) result.get("steps");
            if (steps == null || steps.isEmpty()) {
                log.error("Поле 'steps' пустое или отсутствует");
                throw new IllegalArgumentException("'steps' не может быть пустым");
            }

            log.debug("Успешно распарсен тест-кейс: {}", result.get("title"));
            return result;

        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}. Ответ: {}",
                    e.getMessage(),
                    jsonResponse.substring(0, Math.min(200, jsonResponse.length())));
            throw new RuntimeException("Не удалось распарсить тест-кейс: " + e.getMessage(), e);
        }
    }

    private void validateRequiredField(Map<String, Object> data, String fieldName, String jsonContext) {
        if (!data.containsKey(fieldName) || data.get(fieldName) == null) {
            log.error("Ответ LLM не содержит обязательного поля '{}'. JSON: {}", fieldName, jsonContext);
            throw new IllegalArgumentException("Некорректная структура ответа: отсутствует '" + fieldName + "'");
        }
    }

    private TestCase.TestType parseTestType(String typeStr) {
        if (typeStr == null || typeStr.trim().isEmpty()) {
            return TestCase.TestType.POSITIVE;
        }
        try {
            return TestCase.TestType.valueOf(typeStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Неизвестный тип теста '{}', используем POSITIVE", typeStr);
            return TestCase.TestType.POSITIVE;
        }
    }

    private TestCase.Priority parsePriority(String priorityStr) {
        if (priorityStr == null || priorityStr.trim().isEmpty()) {
            return TestCase.Priority.MEDIUM;
        }
        try {
            return TestCase.Priority.valueOf(priorityStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            log.warn("Неизвестный приоритет '{}', используем MEDIUM", priorityStr);
            return TestCase.Priority.MEDIUM;
        }
    }
}