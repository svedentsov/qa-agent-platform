package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.support.AgentMdcContext;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.application.service.TestCasePersistenceService;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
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
public class TestCaseDraftSkill implements AgentSkill<TestCaseDraftSkill.Context> {

    public static final String NAME = "test-case-draft";
    private static final String TEMPLATE_NAME = "test-case-draft";

    private final UnifiedLlmClient llmClient;
    private final JsonExtractorUtil jsonExtractorUtil;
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
        return Set.of();
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return generateDraftTestCases(context)
                .map(this::buildResult)
                .onErrorResume(e -> {
                    log.error("TestCaseDraftSkill failed: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Draft generation failed: " + e.getMessage()));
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

        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("requirements", context.requirements());

        if (context.additionalContext() != null && !context.additionalContext().isEmpty()) {
            templateParams.put("additionalContext", context.additionalContext());
        }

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

        long startTime = System.currentTimeMillis();

        return llmClient.callWithTemplateForJsonWithTokenUsage(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .flatMap(response -> Mono.deferContextual(ctx -> {
                    AgentMdcContext.restoreFromContext(ctx);
                    
                    long durationMs = System.currentTimeMillis() - startTime;
                    List<TestCasePersistenceService.DraftItem> draftItems = parseDraftResponse(response.text());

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
                }))
                .doOnEach(AgentMdcContext.logOnNext((List<TestCase> saved) -> 
                        log.info("Создано {} черновиков тест-кейсов для source={}",
                                saved.size(), context.sourceId())));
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
                log.warn("Не удалось извлечь JSON из ответа LLM. Сырой ответ: {}", jsonResponse != null && jsonResponse.length() > 500 ? jsonResponse.substring(0, 500) + "..." : jsonResponse);
                return List.of();
            }

            log.debug("Извлечённый JSON (первые 500 символов): {}",
                    cleanedJson.length() > 500 ? cleanedJson.substring(0, 500) + "..." : cleanedJson);

            Map<String, Object> result = jsonExtractorUtil.parseToMap(cleanedJson);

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

        if (context.count() > 0 && filtered.size() > context.count()) {
            filtered = filtered.subList(0, context.count());
            log.debug("Ограничено количество: {} элементов", filtered.size());
        }

        return filtered;
    }

    // ==================== Result Building ====================

    private AgentSkillResult buildResult(List<TestCase> testCases) {
        if (testCases == null) {
            testCases = List.of();
        }

        String summary = String.format("Создано %d черновиков тест-кейсов", testCases.size());

        long positiveCount = testCases.stream()
                .filter(tc -> tc.getType() != null && tc.getType().name().equals("POSITIVE"))
                .count();
        long negativeCount = testCases.stream()
                .filter(tc -> tc.getType() != null && tc.getType().name().equals("NEGATIVE"))
                .count();
        long edgeCaseCount = testCases.stream()
                .filter(tc -> tc.getType() != null && tc.getType().name().equals("EDGE_CASE"))
                .count();

        long criticalCount = testCases.stream()
                .filter(tc -> tc.getPriority() != null && tc.getPriority().name().equals("CRITICAL"))
                .count();
        long highCount = testCases.stream()
                .filter(tc -> tc.getPriority() != null && tc.getPriority().name().equals("HIGH"))
                .count();

        List<UUID> testCaseIds = testCases.stream()
                .map(TestCase::getId)
                .filter(Objects::nonNull)
                .toList();

        Map<String, Object> data = new HashMap<>();
        data.put("testCaseIds", testCaseIds);
        data.put("totalCount", testCases.size());
        data.put("positiveCount", positiveCount);
        data.put("negativeCount", negativeCount);
        data.put("edgeCaseCount", edgeCaseCount);
        data.put("criticalPriorityCount", criticalCount);
        data.put("highPriorityCount", highCount);
        data.put("summary", summary);

        return AgentSkillResult.success(NAME, data);
    }

    // ==================== Context ====================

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
    }
}