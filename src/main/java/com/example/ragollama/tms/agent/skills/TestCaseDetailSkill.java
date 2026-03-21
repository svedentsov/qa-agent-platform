package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.support.TestCaseParsingUtil;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.api.dto.TestCaseStep;
import com.example.ragollama.tms.application.service.TestCasePersistenceService;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для детализации черновиков тест-кейсов.
 * <p>
 * Превращает пункты чек-листа в полноценные тест-кейсы с шагами,
 * предусловиями и ожидаемыми результатами.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseDetailSkill implements AgentSkill<TestCaseDetailSkill.Context, TestCaseDetailSkill.Result> {

    public static final String NAME = "test-case-detail";
    private static final String TEMPLATE_NAME = "test-case-detail";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TestCasePersistenceService persistenceService;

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

        log.info("=== TestCaseDetailSkill: Генерация детальных тест-кейсов ===");
        log.info("Context: projectId={}, sourceId={}, draftId={}", projectId, sourceId, draftId);
        log.info("sourceContent length: {}", sourceContent != null ? sourceContent.length() : "null");
        log.debug("sourceContent preview: {}", sourceContent != null && sourceContent.length() > 200 ? sourceContent.substring(0, 200) + "..." : sourceContent);
        log.info("Количество пунктов черновика: {}", items.size());

        if (items.isEmpty()) {
            log.warn("Получен пустой список пунктов черновика!");
            return Mono.just(List.of());
        }

        items.forEach(item -> log.debug("Пункт черновика: id={}, title='{}', type={}, priority={}",
                item.id(), item.title(), item.type(), item.priority()));

        return Flux.fromIterable(items)
                .index()
                .concatMap(tuple -> {
                    long index = tuple.getT1();
                    DraftItem item = tuple.getT2();

                    log.info("[{}/{}] Обработка пункта: '{}'", index + 1, items.size(), item.title());

                    return generateSingleTestCase(item, sourceContent, projectId, sourceId, draftId)
                            .timeout(java.time.Duration.ofMinutes(2))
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
     * Генерирует один детальный тест-кейс через LLM с использованием FTL-шаблона.
     */
    private Mono<TestCase> generateSingleTestCase(
            DraftItem item,
            String sourceContent,
            UUID projectId,
            UUID sourceId,
            UUID draftId) {

        log.debug("=== Генерация тест-кейса для пункта: '{}' ===", item.title());
        log.debug("Параметры: type={}, priority={}", item.type(), item.priority());

        // Подготавливаем параметры для FTL-шаблона
        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("checklistItem", Map.of(
                "title", item.title(),
                "description", item.description() != null ? item.description() : "",
                "priority", item.priority() != null ? item.priority() : "MEDIUM",
                "type", item.type() != null ? item.type() : "POSITIVE"
        ));
        templateParams.put("sourceContent", sourceContent);

        log.debug("Template params: checklistItem.title='{}', sourceContent length={}",
                item.title(), sourceContent != null ? sourceContent.length() : "null");

        // Измеряем время генерации
        long startTime = System.currentTimeMillis();

        return llmClient.callWithTemplateForTokenUsage(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .doOnNext(response -> log.debug("LLM response received: inputTokens={}, outputTokens={}, text length={}",
                        response.promptTokens(), response.completionTokens(),
                        response.text() != null ? response.text().length() : "null"))
                .map(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    TestCasePersistenceService.DetailedTestCaseData data = parseTestCaseResponse(response.text());
                    return new TestCaseWithTokensAndDuration(data, response.promptTokens(), response.completionTokens(), durationMs);
                })
                .flatMap(tcWithTokens -> persistenceService.saveDetailedTestCase(
                        tcWithTokens.data(), projectId, sourceId, draftId, "test-case-detail-skill",
                        tcWithTokens.inputTokens(), tcWithTokens.outputTokens(), tcWithTokens.durationMs()
                ));
    }

    /**
     * Вспомогательный record для передачи данных тест-кейса с токенами и временем генерации.
     */
    private record TestCaseWithTokensAndDuration(
            TestCasePersistenceService.DetailedTestCaseData data,
            long inputTokens,
            long outputTokens,
            long durationMs
    ) {
    }

    /**
     * Парсит ответ LLM в данные тест-кейса.
     */
    @SuppressWarnings("unchecked")
    private TestCasePersistenceService.DetailedTestCaseData parseTestCaseResponse(String jsonResponse) {
        try {
            log.debug("Парсинг ответа LLM, длина: {}", jsonResponse != null ? jsonResponse.length() : "null");
            log.trace("Сырой ответ LLM: {}", jsonResponse);

            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не найден JSON блок в ответе LLM. Сырой ответ: {}", jsonResponse != null && jsonResponse.length() > 500 ? jsonResponse.substring(0, 500) + "..." : jsonResponse);
                throw new IllegalArgumentException("Не найден JSON блок в ответе LLM");
            }

            log.debug("Извлечённый JSON (первые 500 символов): {}", cleanedJson.length() > 500 ? cleanedJson.substring(0, 500) + "..." : cleanedJson);

            Map<String, Object> tcData;

            // Обрабатываем случай когда LLM вернул массив вместо объекта
            if (cleanedJson.trim().startsWith("[")) {
                // Сначала пробуем распарсить как массив (тип элементов неизвестен)
                try {
                    List<?> dataArray = objectMapper.readValue(cleanedJson, new TypeReference<>() {
                    });
                    if (dataArray.isEmpty()) {
                        throw new IllegalArgumentException("LLM вернул пустой массив");
                    }

                    // Проверяем тип первого элемента
                    Object firstElement = dataArray.get(0);
                    if (firstElement instanceof Map) {
                        // Это массив объектов - берём первый элемент
                        @SuppressWarnings("unchecked")
                        Map<String, Object> firstMap = (Map<String, Object>) firstElement;
                        tcData = firstMap;
                        log.debug("LLM вернул массив объектов, берём первый элемент");
                    } else {
                        // Это массив строк или других примитивов - неверный формат
                        log.error("LLM вернул массив {} вместо объекта. Первый элемент: {}",
                                firstElement.getClass().getSimpleName(), firstElement);
                        throw new IllegalArgumentException("LLM вернул неверный формат JSON: ожидается объект или массив объектов");
                    }
                } catch (IllegalArgumentException e) {
                    throw e;
                } catch (Exception e) {
                    log.error("Ошибка парсинга массива от LLM: {}", e.getMessage());
                    throw new IllegalArgumentException("LLM вернул неверный формат JSON: " + e.getMessage());
                }
            } else {
                tcData = objectMapper.readValue(cleanedJson, new TypeReference<>() {
                });
            }

            // Парсинг полей с использованием утилит
            String title = (String) tcData.getOrDefault("title", "");
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("Title is required in test case response");
            }

            String description = (String) tcData.getOrDefault("description", "");
            TestType type = TestCaseParsingUtil.parseTestType((String) tcData.get("type"));
            Priority priority = TestCaseParsingUtil.parsePriority((String) tcData.get("priority"));
            String preconditions = TestCaseParsingUtil.parsePreconditions(tcData.get("preconditions"));
            List<TestCaseStep> steps = TestCaseParsingUtil.parseSteps(tcData.get("steps"));
            String expectedResult = TestCaseParsingUtil.extractExpectedResult(tcData);
            Map<String, Object> testData = TestCaseParsingUtil.parseTestData(tcData.get("testData"));

            return new TestCasePersistenceService.DetailedTestCaseData(
                    title,
                    description,
                    type,
                    priority,
                    preconditions,
                    steps,
                    expectedResult,
                    testData
            );

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            throw new RuntimeException("Не удалось создать тест-кейс: " + e.getMessage(), e);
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

        // Подсчёт по типам
        long positiveCount = testCases.stream()
                .filter(tc -> tc.getType() == TestType.POSITIVE)
                .count();
        long negativeCount = testCases.stream()
                .filter(tc -> tc.getType() == TestType.NEGATIVE)
                .count();
        long edgeCaseCount = testCases.stream()
                .filter(tc -> tc.getType() == TestType.EDGE_CASE)
                .count();

        return new Result(
                true,
                null,
                testCaseIds,
                testCases.size(),
                positiveCount,
                negativeCount,
                edgeCaseCount,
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
            long positiveCount,
            long negativeCount,
            long edgeCaseCount,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(false, error, List.of(), 0, 0, 0, 0, "Ошибка: " + error);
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
    ) {
    }
}
