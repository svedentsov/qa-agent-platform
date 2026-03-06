package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.api.dto.TestCaseStep;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.model.TestType;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для детализации черновиков тест-кейсов.
 * <p>
 * Превращает пункты чек-листа в полноценные тест-кейсы с шагами,
 * предусловиями и ожидаемыми результатами.
 * <p>
 * Комбинирует:
 * - LLM для генерации детального описания
 * - TestCaseRepository для сохранения
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseDetailSkill implements AgentSkill<TestCaseDetailSkill.Context, TestCaseDetailSkill.Result> {

    public static final String NAME = "test-case-detail";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TestCaseRepository testCaseRepository;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Превращает черновик чек-листа в детальные тест-кейсы";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return generateDetailedTestCases(context)
                .map(this::buildResult)
                .onErrorResume(e -> {
                    log.error("TestCaseDetailSkill failed: {}", e.getMessage(), e);
                    return Mono.just(Result.error("Detail generation failed: " + e.getMessage()));
                });
    }

    /**
     * Генерирует детальные тест-кейсы для каждого пункта черновика.
     */
    private Mono<List<TestCase>> generateDetailedTestCases(Context context) {
        List<DraftItem> items = context.draftItems();
        String sourceContent = context.sourceContent();
        UUID projectId = context.projectId();
        UUID sourceId = context.sourceId();
        UUID draftId = context.draftId();

        log.info("TestCaseDetailSkill: детализация {} пунктов черновика {}", items.size(), draftId);

        return Flux.fromIterable(items)
                .index()
                .concatMap(tuple -> {
                    long index = tuple.getT1();
                    DraftItem item = tuple.getT2();

                    log.info("[{}/{}] Обработка пункта: '{}'", index + 1, items.size(), item.title());

                    return generateSingleTestCase(item, sourceContent, projectId, sourceId, draftId)
                            .timeout(java.time.Duration.ofMinutes(2))
                            .flatMap(testCase -> testCaseRepository.save(testCase)
                                    .doOnSuccess(saved -> log.info("[{}/{}] Сохранен тест-кейс '{}'",
                                            index + 1, items.size(), saved.getTitle())))
                            .doOnError(e -> log.error("[{}/{}] Ошибка при обработке '{}': {}",
                                    index + 1, items.size(), item.title(), e.getMessage()))
                            .onErrorResume(e -> {
                                log.warn("[{}/{}] Пропускаем пункт '{}' из-за ошибки",
                                        index + 1, items.size(), item.title());
                                return Mono.empty();
                            });
                })
                .collectList()
                .doOnNext(saved -> log.info("Успешно создано и сохранено {} тест-кейсов из {} пунктов",
                        saved.size(), items.size()));
    }

    /**
     * Генерирует один детальный тест-кейс через LLM.
     */
    private Mono<TestCase> generateSingleTestCase(
            DraftItem item,
            String sourceContent,
            UUID projectId,
            UUID sourceId,
            UUID draftId) {

        String prompt = buildDetailPrompt(item, sourceContent);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(response -> parseAndBuildTestCase(response, item, projectId, sourceId, draftId));
    }

    /**
     * Строит промпт для детализации тест-кейса.
     */
    private String buildDetailPrompt(DraftItem item, String sourceContent) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - создать детальный тест-кейс на основе пункта чек-листа.\n\n");

        prompt.append("## Описание функции:\n");
        prompt.append(sourceContent).append("\n\n");

        prompt.append("## Пункт чек-листа:\n");
        prompt.append("**Заголовок:** ").append(item.title()).append("\n");
        if (item.description() != null && !item.description().isBlank()) {
            prompt.append("**Описание:** ").append(item.description()).append("\n");
        }
        prompt.append("\n");

        prompt.append("## Задача:\n");
        prompt.append("Создай детальный тест-кейс в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"title\": \"Полное название тест-кейса\",\n");
        prompt.append("  \"type\": \"POSITIVE|NEGATIVE|EDGE_CASE\",\n");
        prompt.append("  \"preconditions\": [\"Предусловие 1\", \"Предусловие 2\"],\n");
        prompt.append("  \"steps\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"step\": \"Описание действия\",\n");
        prompt.append("      \"testData\": \"Тестовые данные (опционально)\",\n");
        prompt.append("      \"expectedResult\": \"Ожидаемый результат шага\"\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"expectedResult\": \"Общий ожидаемый результат тест-кейса\",\n");
        prompt.append("  \"testData\": {\n");
        prompt.append("    \"key\": \"value\"\n");
        prompt.append("  }\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Требования к тест-кейсу:\n");
        prompt.append("1. Название должно быть конкретным и описывать проверяемый сценарий\n");
        prompt.append("2. Шаги должны быть детальными и воспроизводимыми\n");
        prompt.append("3. Каждый шаг должен иметь ожидаемый результат\n");
        prompt.append("4. Предусловия должны включать все необходимые настройки\n");
        prompt.append("5. Тип теста должен соответствовать характеру проверки\n\n");

        prompt.append("Верни только JSON объект без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит ответ LLM и создаёт TestCase.
     */
    @SuppressWarnings("unchecked")
    private TestCase parseAndBuildTestCase(
            String jsonResponse,
            DraftItem item,
            UUID projectId,
            UUID sourceId,
            UUID draftId) {

        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new IllegalArgumentException("Не найден JSON блок в ответе LLM");
            }

            Map<String, Object> tcData = objectMapper.readValue(cleanedJson, new TypeReference<>() {});

            // Парсинг полей
            String title = (String) tcData.getOrDefault("title", item.title());
            TestType type = parseTestType((String) tcData.get("type"));
            Priority priority = parsePriority(item.priority());

            // Парсинг предусловий
            List<String> preconditions = parseStringList(tcData.get("preconditions"));

            // Парсинг шагов
            List<TestCaseStep> steps = parseSteps(tcData.get("steps"));

            // Парсинг testData
            Map<String, Object> testData = parseTestData(tcData.get("testData"));

            // Парсинг ожидаемого результата
            String expectedResult = (String) tcData.get("expectedResult");
            if (expectedResult == null || expectedResult.isBlank()) {
                if (!steps.isEmpty() && steps.get(steps.size() - 1).expectedResult() != null) {
                    expectedResult = steps.get(steps.size() - 1).expectedResult();
                } else {
                    expectedResult = "Успешное выполнение тест-кейса";
                }
            }

            // Сериализация JSON полей
            String stepsJson;
            String testDataJson;
            try {
                stepsJson = objectMapper.writeValueAsString(steps);
                testDataJson = objectMapper.writeValueAsString(testData);
            } catch (JsonProcessingException e) {
                throw new RuntimeException("Ошибка сериализации JSON полей", e);
            }

            OffsetDateTime now = OffsetDateTime.now();

            return TestCase.builder()
                    .projectId(projectId)
                    .sourceId(sourceId)
                    .checklistDraftId(draftId)
                    .title(title)
                    .description(item.description())
                    .type(type)
                    .priority(priority)
                    .status(TestCaseStatus.DRAFT)
                    .preconditions(String.join("\n", preconditions))
                    .stepsJson(Json.of(stepsJson))
                    .expectedResult(expectedResult)
                    .testDataJson(Json.of(testDataJson))
                    .automated(false)
                    .createdBy("test-case-detail-skill")
                    .createdAt(now)
                    .updatedAt(now)
                    .build();

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            throw new RuntimeException("Не удалось создать тест-кейс: " + e.getMessage(), e);
        }
    }

    // ==================== Parsing Helpers ====================

    private TestType parseTestType(String typeStr) {
        if (typeStr == null) {
            return TestType.POSITIVE;
        }
        try {
            return TestType.valueOf(typeStr.toUpperCase());
        } catch (Exception e) {
            return TestType.POSITIVE;
        }
    }

    private Priority parsePriority(String priorityStr) {
        if (priorityStr == null) {
            return Priority.MEDIUM;
        }
        try {
            return Priority.valueOf(priorityStr.toUpperCase());
        } catch (Exception e) {
            return Priority.MEDIUM;
        }
    }

    @SuppressWarnings("unchecked")
    private List<String> parseStringList(Object data) {
        if (data == null) {
            return List.of();
        }
        if (data instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .collect(Collectors.toList());
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    private List<TestCaseStep> parseSteps(Object stepsData) {
        if (stepsData == null) {
            return List.of();
        }

        List<TestCaseStep> steps = new ArrayList<>();

        if (stepsData instanceof List<?> stepsList) {
            for (Object stepObj : stepsList) {
                if (stepObj instanceof Map<?, ?> stepMap) {
                    String step = convertToString(stepMap.get("step"));
                    String testData = convertToString(stepMap.get("testData"));
                    String expectedResult = convertToString(stepMap.get("expectedResult"));
                    steps.add(new TestCaseStep(step, testData, expectedResult));
                } else if (stepObj instanceof String str) {
                    steps.add(new TestCaseStep(str));
                }
            }
        }

        return steps;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseTestData(Object data) {
        if (data == null) {
            return Map.of();
        }
        if (data instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        if (data instanceof String str) {
            return Map.of("value", str);
        }
        return Map.of();
    }

    private String convertToString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return value.toString();
        }
    }

    // ==================== Result Building ====================

    private Result buildResult(List<TestCase> testCases) {
        if (testCases == null) {
            testCases = List.of();
        }

        String summary = String.format("Создано %d детальных тест-кейсов", testCases.size());

        List<UUID> testCaseIds = testCases.stream()
                .map(TestCase::getId)
                .toList();

        return new Result(
                true,
                null,
                testCaseIds,
                testCases.size(),
                summary
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для детализации тест-кейсов.
     */
    public record Context(
            List<DraftItem> draftItems,
            String sourceContent,
            UUID projectId,
            UUID sourceId,
            UUID draftId
    ) {
        /**
         * Создаёт контекст из списка пунктов черновика.
         */
        public static Context fromDraftItems(
                List<DraftItem> draftItems,
                String sourceContent,
                UUID projectId,
                UUID sourceId,
                UUID draftId) {
            return new Context(draftItems, sourceContent, projectId, sourceId, draftId);
        }

        /**
         * Создаёт контекст из Map (для совместимости с AgentContext).
         */
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            List<Map<String, Object>> itemsData = (List<Map<String, Object>>) map.get("draftItems");
            List<DraftItem> draftItems = itemsData.stream()
                    .map(m -> new DraftItem(
                            (String) m.get("id"),
                            (String) m.get("title"),
                            (String) m.get("description"),
                            (String) m.getOrDefault("priority", "MEDIUM"),
                            (String) m.getOrDefault("type", "POSITIVE")
                    ))
                    .toList();

            return new Context(
                    draftItems,
                    (String) map.get("sourceContent"),
                    UUID.fromString((String) map.get("projectId")),
                    UUID.fromString((String) map.get("sourceId")),
                    UUID.fromString((String) map.get("draftId"))
            );
        }
    }

    /**
     * Результат детализации тест-кейсов.
     */
    public record Result(
            boolean success,
            String error,
            List<UUID> testCaseIds,
            int count,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(false, error, List.of(), 0, "Ошибка: " + error);
        }

        /**
         * Проверяет наличие созданных тест-кейсов.
         */
        public boolean hasTestCases() {
            return testCaseIds != null && !testCaseIds.isEmpty();
        }
    }

    /**
     * Пункт черновика для детализации.
     */
    public record DraftItem(
            String id,
            String title,
            String description,
            String priority,
            String type
    ) {}
}