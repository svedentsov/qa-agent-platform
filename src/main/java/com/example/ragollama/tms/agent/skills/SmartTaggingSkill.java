package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Skill для умного тегирования тест-кейсов.
 * <p>
 * Автоматически предлагает теги на основе:
 * - Содержимого тест-кейса
 * - Категории тестирования
 * - Связанных требований
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SmartTaggingSkill implements AgentSkill<SmartTaggingSkill.Context, SmartTaggingSkill.Result> {

    public static final String NAME = "smart-tagging";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    // Предопределённые категории тегов
    private static final Map<String, List<String>> TAG_CATEGORIES = Map.of(
            "type", List.of("smoke", "regression", "integration", "unit", "e2e", "api", "ui"),
            "priority", List.of("critical", "high", "medium", "low"),
            "feature", List.of("auth", "payment", "user-management", "reporting", "search"),
            "layer", List.of("frontend", "backend", "database", "api"),
            "status", List.of("stable", "flaky", "wip", "deprecated")
    );

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Автоматически предлагает теги для тест-кейсов";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return generateTags(context);
    }

    /**
     * Генерирует теги через LLM.
     */
    private Mono<Result> generateTags(Context context) {
        String prompt = buildPrompt(context);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(this::parseTags)
                .map(tags -> buildResult(tags, context))
                .onErrorResume(e -> {
                    log.warn("Smart tagging failed", e);
                    return Mono.just(Result.error("Tagging failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для генерации тегов.
     */
    private String buildPrompt(Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Предложи теги для тест-кейса.\n\n");

        prompt.append("## Тест-кейс:\n");
        prompt.append("**Название:** ").append(context.testCaseTitle()).append("\n");
        if (context.testCaseDescription() != null) {
            prompt.append("**Описание:** ").append(context.testCaseDescription()).append("\n");
        }
        if (context.testCaseSteps() != null && !context.testCaseSteps().isEmpty()) {
            prompt.append("**Шаги:** ").append(String.join(", ", context.testCaseSteps())).append("\n");
        }
        prompt.append("\n");

        prompt.append("## Доступные категории тегов:\n");
        TAG_CATEGORIES.forEach((category, tags) -> {
            prompt.append("- ").append(category).append(": ").append(String.join(", ", tags)).append("\n");
        });
        prompt.append("\n");

        if (context.existingTags() != null && !context.existingTags().isEmpty()) {
            prompt.append("## Существующие теги:\n");
            prompt.append(String.join(", ", context.existingTags())).append("\n\n");
        }

        prompt.append("## Формат ответа (JSON):\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"suggestedTags\": [\"tag1\", \"tag2\", ...],\n");
        prompt.append("  \"categories\": {\n");
        prompt.append("    \"type\": \"значение\",\n");
        prompt.append("    \"priority\": \"значение\",\n");
        prompt.append("    \"feature\": \"значение\",\n");
        prompt.append("    \"layer\": \"значение\"\n");
        prompt.append("  },\n");
        prompt.append("  \"confidence\": 0.85,\n");
        prompt.append("  \"reasoning\": \"Краткое объяснение выбора тегов\"\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит сгенерированные теги.
     */
    private Map<String, Object> parseTags(String response) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Empty JSON from LLM");
                return Map.of("suggestedTags", List.of(), "categories", Map.of());
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Failed to parse tags: {}", response, e);
            return Map.of("suggestedTags", List.of(), "categories", Map.of());
        }
    }

    /**
     * Строит финальный результат.
     */
    @SuppressWarnings("unchecked")
    private Result buildResult(Map<String, Object> tags, Context context) {
        List<String> suggestedTags = (List<String>) tags.getOrDefault("suggestedTags", List.of());
        Map<String, String> categories = (Map<String, String>) tags.getOrDefault("categories", Map.of());
        double confidence = tags.containsKey("confidence")
                ? ((Number) tags.get("confidence")).doubleValue()
                : 0.5;
        String reasoning = (String) tags.getOrDefault("reasoning", "");

        // Фильтруем дубликаты с существующими тегами
        Set<String> existingSet = context.existingTags() != null
                ? new HashSet<>(context.existingTags())
                : Set.of();

        List<String> newTags = suggestedTags.stream()
                .filter(tag -> !existingSet.contains(tag))
                .toList();

        // Определяем категорию теста
        String testCategory = determineTestCategory(categories, suggestedTags);

        return new Result(
                true,
                null,
                context.testCaseId(),
                suggestedTags,
                newTags,
                categories,
                testCategory,
                confidence,
                reasoning,
                generateSummary(suggestedTags.size(), newTags.size())
        );
    }

    /**
     * Определяет категорию теста на основе тегов.
     */
    private String determineTestCategory(Map<String, String> categories, List<String> tags) {
        if (categories.containsKey("type")) {
            return categories.get("type");
        }

        // Определяем по тегам
        if (tags.contains("smoke")) return "smoke";
        if (tags.contains("regression")) return "regression";
        if (tags.contains("integration")) return "integration";
        if (tags.contains("e2e")) return "e2e";

        return "functional";
    }

    /**
     * Генерирует сводку.
     */
    private String generateSummary(int totalTags, int newTags) {
        if (totalTags == 0) {
            return "Теги не предложены";
        }
        return String.format("Предложено %d тегов (%d новых)", totalTags, newTags);
    }

    // ==================== Context & Result ====================

    /**
     * Контекст тегирования.
     */
    public record Context(
            String testCaseId,
            String testCaseTitle,
            String testCaseDescription,
            List<String> testCaseSteps,
            List<String> existingTags,
            boolean includeReasoning
    ) {
        /**
         * Создаёт минимальный контекст.
         */
        public static Context forTestCase(String testCaseId, String testCaseTitle) {
            return new Context(testCaseId, testCaseTitle, null, null, null, false);
        }

        /**
         * Создаёт контекст с описанием.
         */
        public static Context withDescription(String testCaseId, String testCaseTitle, String description) {
            return new Context(testCaseId, testCaseTitle, description, null, null, false);
        }

        /**
         * Создаёт полный контекст.
         */
        public static Context full(
                String testCaseId,
                String testCaseTitle,
                String description,
                List<String> steps,
                List<String> existingTags) {
            return new Context(testCaseId, testCaseTitle, description, steps, existingTags, true);
        }
    }

    /**
     * Результат тегирования.
     */
    public record Result(
            boolean success,
            String error,
            String testCaseId,
            List<String> suggestedTags,
            List<String> newTags,
            Map<String, String> categories,
            String testCategory,
            double confidence,
            String reasoning,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(
                    false, error,
                    null, List.of(), List.of(),
                    Map.of(), "unknown", 0, "", "Ошибка: " + error
            );
        }

        /**
         * Проверяет, есть ли предложенные теги.
         */
        public boolean hasSuggestedTags() {
            return !suggestedTags.isEmpty();
        }

        /**
         * Проверяет, есть ли новые теги.
         */
        public boolean hasNewTags() {
            return !newTags.isEmpty();
        }

        /**
         * Проверяет высокую уверенность.
         */
        public boolean isHighConfidence() {
            return confidence >= 0.7;
        }
    }
}