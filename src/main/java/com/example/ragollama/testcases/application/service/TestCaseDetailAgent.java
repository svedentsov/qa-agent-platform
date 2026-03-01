package com.example.ragollama.testcases.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.ToolAgent;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.testcases.api.dto.TestCaseStep;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.model.Priority;
import com.example.ragollama.testcases.domain.model.TestCaseStatus;
import com.example.ragollama.testcases.domain.model.TestType;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
    private final TestCaseRepository testCaseRepository;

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

        return generateTestCasesForItems(draftItems, sourceContent, projectId, sourceId, draftId)
                .map(testCases -> {
                    String summary = String.format("Создано %d тест-кейсов", testCases.size());
                    log.info("{} из черновика {}", summary, draftId);

                    // Извлекаем только ID тест-кейсов, чтобы избежать проблем сериализации Json полей
                    List<String> testCaseIds = testCases.stream()
                            .map(tc -> tc.getId().toString())
                            .toList();

                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            summary,
                            Map.of(
                                    "testCaseIds", testCaseIds,
                                    "count", testCases.size(),
                                    "draftId", draftId,
                                    "projectId", projectId,
                                    "sourceId", sourceId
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

        log.info("Начинаем генерацию {} тест-кейсов для черновика {}", items.size(), draftId);

        // Последовательная обработка элементов с немедленным сохранением успешных
        return Flux.fromIterable(items)
                .index() // Добавляем индекс для логирования
                .concatMap(tuple -> {
                    long index = tuple.getT1();
                    Map<String, Object> item = tuple.getT2();
                    String itemTitle = (String) item.get("title");
                    String itemDesc = (String) item.get("description");
                    String priority = (String) item.getOrDefault("priority", "MEDIUM");

                    log.info("[{}/{}] Обработка пункта: '{}'", index + 1, items.size(), itemTitle);

                    return generateSingleTestCaseReactive(itemTitle, itemDesc, sourceContent,
                            projectId, sourceId, draftId, priority)
                            // Таймаут на всю операцию генерации одного тест-кейса
                            .timeout(java.time.Duration.ofMinutes(2))
                            // При успешной генерации - сразу сохраняем в БД
                            .flatMap(testCase -> testCaseRepository.save(testCase)
                                    .doOnSuccess(saved -> log.info("[{}/{}] Сохранен тест-кейс '{}'",
                                            index + 1, items.size(), saved.getTitle()))
                            )
                            .doOnError(e -> log.error("[{}/{}] Ошибка при обработке '{}': {}",
                                    index + 1, items.size(), itemTitle, e.getMessage(), e))
                            .onErrorResume(e -> {
                                // Любая ошибка - пропускаем элемент и продолжаем с остальными
                                log.warn("[{}/{}] Пропускаем пункт '{}' из-за ошибки",
                                        index + 1, items.size(), itemTitle);
                                return Mono.empty();
                            })
                            .doFinally(sig -> log.debug("[{}/{}] Завершена обработка '{}' (сигнал: {})",
                                    index + 1, items.size(), itemTitle, sig));
                })
                .collectList()
                .doOnNext(saved -> log.info("Завершено. Успешно создано и сохранено {} тест-кейсов из {} пунктов черновика",
                        saved.size(), items.size()));
    }

    private Mono<TestCase> generateSingleTestCaseReactive(String itemTitle, String itemDesc,
                                                          String sourceContent, String projectId,
                                                          String sourceId, String draftId, String priority) {
        log.debug("Генерация тест-кейса для: {}", itemTitle);

        return promptService.renderAsync("testCaseDetailPrompt", Map.of(
                        "checklist_item", itemTitle + ": " + itemDesc,
                        "feature_description", sourceContent,
                        "context", "Создано из чек-листа"
                ))
                .flatMap(promptText -> {
                    log.debug("Отправка запроса к LLM для: {}", itemTitle);
                    return llmClient.callChat(new Prompt(promptText), ModelCapability.BALANCED, true);
                })
                .flatMap(result -> {
                    if (result == null) {
                        return Mono.error(new RuntimeException("LLM вернул пустой ответ"));
                    }

                    String jsonResponse = result.getT1();
                    log.debug("Получен ответ от LLM для: {} (длина: {})", itemTitle, jsonResponse.length());

                    return Mono.fromCallable(() -> parseAndValidateTestCaseResponse(jsonResponse))
                            .subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());
                })
                .flatMap(tcData -> {
                    log.debug("Успешно распарсен тест-кейс: {}", tcData.get("title"));

                    TestType type = parseTestType((String) tcData.get("type"));
                    Priority testPriority = parsePriority(priority);

                    // Парсинг шагов с поддержкой новой структуры (объекты с testData и expectedResult)
                    List<TestCaseStep> steps = parseSteps(tcData.get("steps"));
                    @SuppressWarnings("unchecked")
                    List<String> preconditions = (List<String>) tcData.getOrDefault("preconditions", List.of());

                    // Обработка testData - может быть Map или String
                    Object testDataRaw = tcData.get("testData");
                    Map<String, Object> testData;
                    if (testDataRaw instanceof Map<?, ?>) {
                        testData = (Map<String, Object>) testDataRaw;
                    } else if (testDataRaw instanceof String) {
                        testData = Map.of("value", testDataRaw);
                    } else {
                        testData = Map.of();
                    }

                    String stepsJson;
                    String testDataJson;
                    try {
                        stepsJson = objectMapper.writeValueAsString(steps);
                        testDataJson = objectMapper.writeValueAsString(testData);
                    } catch (Exception e) {
                        return Mono.error(new RuntimeException("Ошибка сериализации JSON полей", e));
                    }

                    // Обработка expectedResult - гарантируем, что не будет null
                    String expectedResult = (String) tcData.get("expectedResult");
                    if (expectedResult == null || expectedResult.isBlank()) {
                        // Пытаемся извлечь из последнего шага
                        if (!steps.isEmpty() && steps.get(steps.size() - 1).expectedResult() != null) {
                            expectedResult = steps.get(steps.size() - 1).expectedResult();
                        } else {
                            expectedResult = "Успешное выполнение тест-кейса";
                        }
                    }

                    TestCase testCase = TestCase.builder()
                            .projectId(UUID.fromString(projectId))
                            .sourceId(UUID.fromString(sourceId))
                            .checklistDraftId(UUID.fromString(draftId))
                            .title((String) tcData.get("title"))
                            .description(itemDesc)
                            .type(type)
                            .priority(testPriority)
                            .status(TestCaseStatus.DRAFT)
                            .preconditions(String.join("\n", preconditions))
                            .stepsJson(Json.of(stepsJson))
                            .expectedResult(expectedResult)
                            .testDataJson(Json.of(testDataJson))
                            .automated(false)
                            .createdBy("test-case-detail-agent")
                            .createdAt(OffsetDateTime.now())
                            .updatedAt(OffsetDateTime.now())
                            .build();

                    return Mono.just(testCase);
                });
    }


    @SuppressWarnings("unchecked")
    private Map<String, Object> parseAndValidateTestCaseResponse(String jsonResponse) {
        if (jsonResponse == null || jsonResponse.trim().isEmpty()) {
            throw new IllegalArgumentException("Пустой ответ от LLM");
        }
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new IllegalArgumentException("Не найден JSON блок в ответе LLM");
            }

            // Сначала парсим как Object, чтобы определить тип
            Object parsed = objectMapper.readValue(cleanedJson, Object.class);

            if (parsed instanceof List<?>) {
                // Если массив, ищем первый объект-элемент
                List<?> list = (List<?>) parsed;
                if (list.isEmpty()) {
                    throw new IllegalArgumentException("LLM вернул пустой массив");
                }
                
                // Ищем первый элемент, который является Map (объектом)
                for (Object item : list) {
                    if (item instanceof Map<?, ?>) {
                        log.debug("Найден объект в массиве на позиции {}", list.indexOf(item));
                        return (Map<String, Object>) item;
                    }
                }
                
                // Если ни одного объекта не найдено, логируем и пробуем создать из первого элемента
                Object first = list.get(0);
                log.warn("Массив не содержит объектов. Первый элемент типа: {}, значение: {}", 
                        first != null ? first.getClass().getSimpleName() : "null",
                        first != null ? first.toString().substring(0, Math.min(100, first.toString().length())) : "null");
                
                // Если первый элемент - строка, возможно это просто название тест-кейса
                if (first instanceof String str && !str.isBlank()) {
                    log.info("Создаём тест-кейс из строкового элемента: {}", str.substring(0, Math.min(50, str.length())));
                    return Map.of(
                        "title", str,
                        "type", "POSITIVE",
                        "steps", List.of(),
                        "expectedResult", "Успешное выполнение",
                        "preconditions", List.of()
                    );
                }
                
                throw new IllegalArgumentException("Массив не содержит объектов-тест-кейсов. Тип первого элемента: " + 
                        (first != null ? first.getClass().getSimpleName() : "null"));
            } else if (parsed instanceof Map<?, ?>) {
                // Обычный объект
                return (Map<String, Object>) parsed;
            } else {
                throw new IllegalArgumentException("Ответ LLM не является объектом или массивом. Тип: " + 
                        (parsed != null ? parsed.getClass().getSimpleName() : "null"));
            }
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException("Не удалось распарсить тест-кейс: " + e.getMessage(), e);
        }
    }

    private TestType parseTestType(String typeStr) {
        try {
            return TestType.valueOf(typeStr.toUpperCase());
        } catch (Exception e) {
            return TestType.POSITIVE;
        }
    }

    private Priority parsePriority(String priorityStr) {
        try {
            return Priority.valueOf(priorityStr.toUpperCase());
        } catch (Exception e) {
            return Priority.MEDIUM;
        }
    }

    /**
     * Парсит шаги из ответа LLM, поддерживая как новый формат (объекты),
     * так и старый формат (строки) для обратной совместимости.
     */
    @SuppressWarnings("unchecked")
    private List<TestCaseStep> parseSteps(Object stepsData) {
        if (stepsData == null) {
            return List.of();
        }

        List<TestCaseStep> steps = new ArrayList<>();

        if (stepsData instanceof List<?>) {
            List<Object> stepsList = (List<Object>) stepsData;

            for (Object stepObj : stepsList) {
                if (stepObj instanceof Map<?, ?>) {
                    // Новый формат: объект с полями step, testData, expectedResult
                    Map<String, Object> stepMap = (Map<String, Object>) stepObj;
                    String step = convertToString(stepMap.get("step"));
                    String testData = convertToString(stepMap.get("testData"));
                    String expectedResult = convertToString(stepMap.get("expectedResult"));
                    steps.add(new TestCaseStep(step, testData, expectedResult));
                } else if (stepObj instanceof String) {
                    // Старый формат: просто строка
                    steps.add(new TestCaseStep((String) stepObj));
                }
            }
        }

        return steps;
    }

    /**
     * Конвертирует значение из LLM в строку (обрабатывает String, Map, List и т.д.)
     */
    private String convertToString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        // Если это Map или List, конвертируем в JSON строку
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return value.toString();
        }
    }
}
