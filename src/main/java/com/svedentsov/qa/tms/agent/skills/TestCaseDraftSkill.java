package com.svedentsov.qa.tms.agent.skills;

import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.application.service.TestCasePersistenceService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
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
    private static final int MAX_REQUIREMENTS_CHARS = 16_000;
    private static final int REQUIREMENTS_HEAD_CHARS = 6_000;
    private static final int REQUIREMENTS_SIGNAL_CHARS = 4_000;
    private static final int REQUIREMENTS_TAIL_CHARS = 6_000;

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
        log.info("Генерация черновиков тест-кейсов: projectId={}, sourceId={}", context.projectId(), context.sourceId());
        log.info("Requirements length: {}", context.requirements() != null ? context.requirements().length() : "null");
        log.debug("Requirements content: {}", context.requirements());
        int maxCount = context.count() > 0 ? context.count() : 10;
        int adaptiveTargetCount = calculateAdaptiveTargetCount(context.requirements(), maxCount);
        log.info("Test types: {}, maxCount: {}, adaptiveTargetCount: {}, priority: {}", context.testTypes(), maxCount, adaptiveTargetCount, context.priority());

        String preparedRequirements = prepareRequirementsForPrompt(context.requirements());
        log.info("Prepared requirements length for LLM: {} (original: {})",
                preparedRequirements != null ? preparedRequirements.length() : "null",
                context.requirements() != null ? context.requirements().length() : "null");

        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("requirements", preparedRequirements);

        if (context.additionalContext() != null && !context.additionalContext().isEmpty()) {
            templateParams.put("additionalContext", context.additionalContext());
        }

        if (context.testTypes() != null && !context.testTypes().isEmpty()) {
            templateParams.put("testTypes", context.testTypes());
        }
        templateParams.put("count", maxCount);
        templateParams.put("maxCount", maxCount);
        templateParams.put("suggestedCount", adaptiveTargetCount);
        if (context.priority() != null && !context.priority().isBlank()) {
            templateParams.put("priority", context.priority());
        }

        log.debug("Template params: {}", templateParams.keySet());

        long startTime = System.currentTimeMillis();

        return llmClient.callWithTemplateForJsonWithTokenUsage(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    List<TestCasePersistenceService.DraftItem> draftItems = parseDraftResponse(response.text());
                    if (draftItems.isEmpty()) {
                        return Mono.error(new IllegalStateException(
                                "LLM response does not contain any valid draftItems"));
                    }

                    List<TestCasePersistenceService.DraftItem> filteredItems = filterDraftItems(draftItems, context);
                    if (filteredItems.isEmpty()) {
                        return Mono.error(new IllegalStateException(
                                "LLM generated draftItems, but all items were filtered out by requested test types"));
                    }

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
    private int calculateAdaptiveTargetCount(String requirements, int maxCount) {
        int normalizedMax = Math.max(1, maxCount);
        if (requirements == null || requirements.isBlank()) {
            return Math.min(5, normalizedMax);
        }

        int textLength = requirements.length();
        int sentenceCount = (int) Arrays.stream(requirements.split("[.!?\\n]+"))
                .map(String::trim)
                .filter(part -> !part.isEmpty())
                .count();

        int structuredItemsCount = (int) requirements.lines()
                .map(String::trim)
                .filter(line -> line.startsWith("- ")
                        || line.startsWith("* ")
                        || line.matches("^\\d+[\\.)].*"))
                .count();

        String normalizedText = requirements.toLowerCase(Locale.ROOT);
        int conditionSignals = countKeywordSignals(normalizedText);

        double complexityScore = sentenceCount
                + structuredItemsCount * 1.5
                + conditionSignals * 0.7
                + Math.min(8.0, textLength / 350.0);

        int adaptive = (int) Math.ceil(complexityScore / 2.0) + 1;
        adaptive = Math.max(1, adaptive);

        int softCap = textLength < 300
                ? 4
                : textLength < 700
                ? 7
                : textLength < 1500
                ? 10
                : normalizedMax;

        adaptive = Math.min(adaptive, softCap);
        return Math.min(adaptive, normalizedMax);
    }

    private int countKeywordSignals(String text) {
        List<String> markers = List.of(
                " if ",
                " when ",
                " and ",
                " or ",
                " unless ",
                " если ",
                " когда ",
                " и ",
                " или ",
                " validation",
                " error",
                " boundary",
                " валидац",
                " ошиб",
                " гранич"
        );

        int signals = 0;
        for (String marker : markers) {
            if (text.contains(marker)) {
                signals++;
            }
        }
        return signals;
    }

    private String prepareRequirementsForPrompt(String requirements) {
        if (requirements == null || requirements.length() <= MAX_REQUIREMENTS_CHARS) {
            return requirements;
        }

        String head = requirements.substring(0, Math.min(REQUIREMENTS_HEAD_CHARS, requirements.length()));
        String tail = requirements.substring(Math.max(0, requirements.length() - REQUIREMENTS_TAIL_CHARS));
        String signalLines = collectSignalLines(requirements);

        return """
                [DOCUMENT TRUNCATED FOR LLM INPUT]
                The original source is too large, so this prompt keeps the beginning, key requirement lines, and the end.
                Generate tests only from the material below.

                [BEGINNING]
                %s

                [KEY LINES]
                %s

                [ENDING]
                %s
                """.formatted(head, signalLines, tail);
    }

    private String collectSignalLines(String requirements) {
        StringBuilder result = new StringBuilder();
        for (String line : requirements.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || !isSignalLine(trimmed)) {
                continue;
            }
            if (result.length() + trimmed.length() + 1 > REQUIREMENTS_SIGNAL_CHARS) {
                break;
            }
            result.append(trimmed).append('\n');
        }
        return result.isEmpty() ? "[No additional key lines selected]" : result.toString().trim();
    }

    private boolean isSignalLine(String line) {
        String lower = line.toLowerCase(Locale.ROOT);
        return lower.startsWith("#")
                || lower.startsWith("-")
                || lower.matches("^\\d+[\\.)].*")
                || lower.contains("сценар")
                || lower.contains("услов")
                || lower.contains("триггер")
                || lower.contains("workflow")
                || lower.contains("rollback")
                || lower.contains("roll back")
                || lower.contains("api")
                || lower.contains("event")
                || lower.contains("status")
                || lower.contains("topic")
                || lower.contains("endpoint")
                || lower.contains("positive")
                || lower.contains("negative")
                || lower.contains("edge");
    }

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

            if (items == null) {
                items = result.get("test_cases");
                if (items != null) {
                    log.debug("Key 'draftItems' was not found, using 'test_cases'");
                }
            }
            if (items == null) {
                items = result.get("testCases");
                if (items != null) {
                    log.debug("Key 'draftItems' was not found, using 'testCases'");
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
