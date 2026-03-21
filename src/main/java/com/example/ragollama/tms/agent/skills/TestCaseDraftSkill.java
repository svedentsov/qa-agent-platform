package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.application.service.TestCasePersistenceService;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для генерации черновиков тест-кейсов.
 * <p>
 * Создаёт тест-кейсы со статусом DRAFT на основе требований.
 * Это первый этап workflow генерации тест-кейсов.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseDraftSkill implements AgentSkill<TestCaseDraftSkill.Context, TestCaseDraftSkill.Result> {

    public static final String NAME = "test-case-draft";
    private static final String TEMPLATE_NAME = "test-case-draft";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final PromptService promptService;
    private final TestCasePersistenceService persistenceService;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Генерирует тест-кейсы (черновики) на основе требований";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return generateDraftTestCases(context)
                .map(this::buildResult)
                .onErrorResume(e -> {
                    log.error("TestCaseDraftSkill failed: {}", e.getMessage(), e);
                    return Mono.just(Result.error("Draft generation failed: " + e.getMessage()));
                });
    }

    /**
     * Генерирует черновики тест-кейсов через LLM с использованием FTL-шаблона.
     */
    private Mono<List<TestCase>> generateDraftTestCases(Context context) {
        log.info("=== Генерация черновиков тест-кейсов ===");
        log.info("Context: projectId={}, sourceId={}", context.projectId(), context.sourceId());
        log.info("Requirements length: {}", context.requirements() != null ? context.requirements().length() : "null");
        log.debug("Requirements content: {}", context.requirements());
        log.info("Test types: {}, count: {}, priority: {}", context.testTypes(), context.count(), context.priority());
        
        // Подготавливаем параметры для шаблона
        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("requirements", context.requirements());

        if (context.additionalContext() != null && !context.additionalContext().isEmpty()) {
            templateParams.put("additionalContext", context.additionalContext());
        }

        // Новые параметры генерации
        if (context.testTypes() != null && !context.testTypes().isEmpty()) {
            templateParams.put("testTypes", context.testTypes());
        }
        if (context.count() > 0) {
            templateParams.put("count", context.count());
        }
        if (context.priority() != null && !context.priority().isBlank()) {
            templateParams.put("priority", context.priority());
        }
        
        log.debug("Template params: {}", templateParams.keySet());

        // Измеряем время генерации
        long startTime = System.currentTimeMillis();

        // Используем callWithTemplateForJsonWithTokenUsage для вызова LLM с шаблоном и получением токенов
        return llmClient.callWithTemplateForJsonWithTokenUsage(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    List<TestCasePersistenceService.DraftItem> draftItems = parseDraftResponse(response.text());

                    // Фильтрация по типам и ограничение количества
                    List<TestCasePersistenceService.DraftItem> filteredItems = filterDraftItems(draftItems, context);

                    log.info("LLM call completed: inputTokens={}, outputTokens={}, totalTokens={}, durationMs={}, filtered={}/{}",
                            response.promptTokens(), response.completionTokens(), response.totalTokens(), durationMs,
                            filteredItems.size(), draftItems.size());

                    return persistenceService.saveDraftsWithTokensAndDuration(
                            filteredItems,
                            context.projectId(),
                            context.sourceId(),
                            "test-case-draft-skill",
                            response.promptTokens(),
                            response.completionTokens(),
                            durationMs
                    );
                })
                .doOnNext(saved -> log.info("Создано {} черновиков тест-кейсов для source={}",
                        saved.size(), context.sourceId()));
    }

    /**
     * Парсит ответ LLM.
     */
    @SuppressWarnings("unchecked")
    private List<TestCasePersistenceService.DraftItem> parseDraftResponse(String jsonResponse) {
        try {
            log.debug("Парсинг ответа LLM, длина: {}", jsonResponse != null ? jsonResponse.length() : "null");
            log.trace("Сырой ответ LLM: {}", jsonResponse);
            
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Сырой ответ: {}", 
                        jsonResponse != null && jsonResponse.length() > 500 
                                ? jsonResponse.substring(0, 500) + "..." 
                                : jsonResponse);
                return List.of();
            }
            
            log.debug("Извлечённый JSON (первые 500 символов): {}", 
                    cleanedJson.length() > 500 ? cleanedJson.substring(0, 500) + "..." : cleanedJson);

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
            
            // Поддерживаем оба ключа: draftItems (ожидаемый) и checklist (fallback для совместимости с LLM)
            Object items = result.get("draftItems");
            if (items == null) {
                items = result.get("checklist");
                if (items != null) {
                    log.debug("Ключ 'draftItems' не найден, используем 'checklist'");
                }
            }

            if (items instanceof List<?> itemsList) {
                log.debug("Найдено {} элементов в массиве", itemsList.size());
                
                List<TestCasePersistenceService.DraftItem> parsedItems = itemsList.stream()
                        .map(item -> {
                            if (item instanceof Map<?, ?> map) {
                                String id = map.containsKey("id") ? (String) map.get("id") : UUID.randomUUID().toString();
                                String priority = map.containsKey("priority") ? (String) map.get("priority") : "MEDIUM";
                                String type = map.containsKey("type") ? (String) map.get("type") : "POSITIVE";
                                String title = (String) map.get("title");
                                String description = (String) map.get("description");
                                
                                log.debug("Парсинг элемента: title='{}', type={}, priority={}", title, type, priority);
                                
                                return new TestCasePersistenceService.DraftItem(
                                        id,
                                        title,
                                        description,
                                        priority,
                                        type
                                );
                            }
                            return null;
                        })
                        .filter(Objects::nonNull)
                        .filter(item -> item.title() != null && !item.title().isBlank())
                        .toList();
                
                log.info("Успешно распарсено {} черновиков тест-кейсов", parsedItems.size());
                return parsedItems;
            }

            log.warn("Ответ LLM не содержит массив draftItems. Ключи: {}", result.keySet());
            return List.of();
        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            log.debug("Проблемный JSON: {}", jsonResponse);
            throw new RuntimeException("Не удалось распарсить ответ", e);
        }
    }

    /**
     * Фильтрует черновики по типам и ограничивает количество.
     */
    private List<TestCasePersistenceService.DraftItem> filterDraftItems(
            List<TestCasePersistenceService.DraftItem> items,
            Context context) {

        if (items == null || items.isEmpty()) {
            return List.of();
        }

        List<TestCasePersistenceService.DraftItem> filtered = items;

        // Фильтрация по разрешённым типам
        if (context.testTypes() != null && !context.testTypes().isEmpty()) {
            Set<String> allowedTypes = context.testTypes().stream()
                    .map(String::toUpperCase)
                    .collect(Collectors.toSet());

            filtered = filtered.stream()
                    .filter(item -> allowedTypes.contains(item.type().toUpperCase()))
                    .toList();

            log.debug("Отфильтровано по типам {}: {} из {} элементов",
                    allowedTypes, filtered.size(), items.size());
        }

        // Ограничение количества
        if (context.count() > 0 && filtered.size() > context.count()) {
            filtered = filtered.subList(0, context.count());
            log.debug("Ограничено количество: {} элементов", filtered.size());
        }

        return filtered;
    }

    // ==================== Result Building ====================

    private Result buildResult(List<TestCase> testCases) {
        if (testCases == null) {
            testCases = List.of();
        }

        String summary = String.format("Создано %d черновиков тест-кейсов", testCases.size());

        // Подсчёт по типам
        long positiveCount = testCases.stream()
                .filter(tc -> tc.getType() != null && tc.getType().name().equals("POSITIVE"))
                .count();
        long negativeCount = testCases.stream()
                .filter(tc -> tc.getType() != null && tc.getType().name().equals("NEGATIVE"))
                .count();
        long edgeCaseCount = testCases.stream()
                .filter(tc -> tc.getType() != null && tc.getType().name().equals("EDGE_CASE"))
                .count();

        // Подсчёт по приоритетам
        long criticalCount = testCases.stream()
                .filter(tc -> tc.getPriority() != null && tc.getPriority().name().equals("CRITICAL"))
                .count();
        long highCount = testCases.stream()
                .filter(tc -> tc.getPriority() != null && tc.getPriority().name().equals("HIGH"))
                .count();

        // Извлекаем ID сохранённых тест-кейсов
        List<UUID> testCaseIds = testCases.stream()
                .map(TestCase::getId)
                .filter(Objects::nonNull)
                .toList();

        return new Result(
                true,
                null,
                testCaseIds,
                testCases.size(),
                positiveCount,
                negativeCount,
                edgeCaseCount,
                criticalCount,
                highCount,
                summary
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для генерации черновиков.
     */
    public record Context(
            String requirements,
            String additionalContext,
            UUID projectId,
            UUID sourceId,
            List<String> testTypes,
            int count,
            String priority
    ) {
        /**
         * Создаёт контекст из требований с параметрами по умолчанию.
         */
        public static Context fromRequirements(String requirements, UUID projectId, UUID sourceId) {
            return new Context(requirements, null, projectId, sourceId,
                    List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"), 10, "AUTO");
        }

        /**
         * Создаёт контекст из Map (для совместимости с AgentContext).
         */
        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            List<String> testTypes = (List<String>) map.get("testTypes");
            if (testTypes == null || testTypes.isEmpty()) {
                testTypes = List.of("POSITIVE", "NEGATIVE", "EDGE_CASE");
            }

            Integer count = (Integer) map.get("count");
            if (count == null || count <= 0) {
                count = 10;
            }

            String priority = (String) map.get("priority");
            if (priority == null || priority.isBlank()) {
                priority = "AUTO";
            }

            return new Context(
                    (String) map.get("sourceContent"),
                    (String) map.get("additionalContext"),
                    UUID.fromString((String) map.get("projectId")),
                    UUID.fromString((String) map.get("sourceId")),
                    testTypes,
                    count,
                    priority
            );
        }

        /**
         * Создаёт контекст с полными параметрами.
         */
        public static Context withParams(
                String requirements,
                String additionalContext,
                UUID projectId,
                UUID sourceId,
                List<String> testTypes,
                int count,
                String priority) {
            return new Context(requirements, additionalContext, projectId, sourceId,
                    testTypes != null ? testTypes : List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"),
                    count > 0 ? count : 10,
                    priority != null ? priority : "AUTO");
        }
    }

    /**
     * Результат генерации черновиков.
     */
    public record Result(
            boolean success,
            String error,
            List<UUID> testCaseIds,
            int totalCount,
            long positiveCount,
            long negativeCount,
            long edgeCaseCount,
            long criticalPriorityCount,
            long highPriorityCount,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(false, error, List.of(), 0, 0, 0, 0, 0, 0, "Ошибка: " + error);
        }

        /**
         * Проверяет наличие созданных тест-кейсов.
         */
        public boolean hasTestCases() {
            return testCaseIds != null && !testCaseIds.isEmpty();
        }
    }
}