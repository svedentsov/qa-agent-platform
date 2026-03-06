package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для генерации чек-листов тестирования.
 * 
 * Создаёт структурированные чек-листы на основе:
 * - Требований к функциональности
 * - Описания системы
 * - Типа тестирования
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChecklistGenerationSkill implements AgentSkill<ChecklistGenerationSkill.Context, ChecklistGenerationSkill.Result> {

    public static final String NAME = "checklist-generation";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Генерирует чек-листы тестирования на основе требований";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return generateChecklist(context);
    }

    /**
     * Генерирует чек-лист через LLM.
     */
    private Mono<Result> generateChecklist(Context context) {
        String prompt = buildPrompt(context);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(this::parseChecklist)
                .map(checklist -> buildResult(checklist, context))
                .onErrorResume(e -> {
                    log.warn("Checklist generation failed", e);
                    return Mono.just(Result.error("Generation failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для генерации.
     */
    private String buildPrompt(Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Создай чек-лист тестирования.\n\n");

        prompt.append("## Функциональность:\n");
        prompt.append(context.functionality()).append("\n\n");

        if (context.description() != null && !context.description().isEmpty()) {
            prompt.append("## Описание:\n");
            prompt.append(context.description()).append("\n\n");
        }

        prompt.append("## Тип тестирования: ").append(context.testType()).append("\n\n");

        prompt.append("## Формат ответа (JSON):\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"title\": \"Название чек-листа\",\n");
        prompt.append("  \"sections\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"name\": \"Название секции\",\n");
        prompt.append("      \"items\": [\n");
        prompt.append("        {\n");
        prompt.append("          \"id\": \"1.1\",\n");
        prompt.append("          \"description\": \"Описание проверки\",\n");
        prompt.append("          \"priority\": \"HIGH|MEDIUM|LOW\",\n");
        prompt.append("          \"category\": \"functional|ui|security|performance\"\n");
        prompt.append("        }\n");
        prompt.append("      ]\n");
        prompt.append("    }\n");
        prompt.append("  ]\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Требования к чек-листу:\n");
        prompt.append("1. Группируй проверки по логическим секциям\n");
        prompt.append("2. Каждый пункт должен быть конкретным и проверяемым\n");
        prompt.append("3. Указывай приоритет для каждой проверки\n");
        prompt.append("4. Покрой все основные сценарии использования\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит сгенерированный чек-лист.
     */
    private Map<String, Object> parseChecklist(String response) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Empty JSON from LLM");
                return Map.of("title", "Empty Checklist", "sections", List.of());
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            log.error("Failed to parse checklist: {}", response, e);
            return Map.of("title", "Parse Error", "sections", List.of());
        }
    }

    /**
     * Строит финальный результат.
     */
    @SuppressWarnings("unchecked")
    private Result buildResult(Map<String, Object> checklist, Context context) {
        String title = (String) checklist.getOrDefault("title", "Чек-лист тестирования");
        List<Map<String, Object>> sections = (List<Map<String, Object>>) checklist.getOrDefault("sections", List.of());

        // Подсчёт элементов
        int totalItems = 0;
        int highPriorityItems = 0;
        Set<String> categories = new HashSet<>();

        for (Map<String, Object> section : sections) {
            List<Map<String, Object>> items = (List<Map<String, Object>>) section.getOrDefault("items", List.of());
            totalItems += items.size();

            for (Map<String, Object> item : items) {
                String priority = (String) item.get("priority");
                if ("HIGH".equals(priority)) {
                    highPriorityItems++;
                }
                String category = (String) item.get("category");
                if (category != null) {
                    categories.add(category);
                }
            }
        }

        return new Result(
                true,
                null,
                title,
                sections,
                totalItems,
                sections.size(),
                highPriorityItems,
                new ArrayList<>(categories),
                generateSummary(title, totalItems, sections.size())
        );
    }

    /**
     * Генерирует сводку.
     */
    private String generateSummary(String title, int totalItems, int sectionsCount) {
        return String.format("Чек-лист '%s': %d проверок в %d секциях", title, totalItems, sectionsCount);
    }

    // ==================== Context & Result ====================

    /**
     * Контекст генерации чек-листа.
     */
    public record Context(
            String functionality,
            String description,
            String testType,
            String projectId,
            int maxItems
    ) {
        /**
         * Создаёт контекст для функциональности.
         */
        public static Context forFunctionality(String functionality) {
            return new Context(functionality, null, "functional", null, 50);
        }

        /**
         * Создаёт контекст с описанием.
         */
        public static Context withDescription(String functionality, String description) {
            return new Context(functionality, description, "functional", null, 50);
        }

        /**
         * Создаёт полный контекст.
         */
        public static Context full(String functionality, String description, String testType, String projectId) {
            return new Context(functionality, description, testType, projectId, 50);
        }
    }

    /**
     * Результат генерации чек-листа.
     */
    public record Result(
            boolean success,
            String error,
            String title,
            List<Map<String, Object>> sections,
            int totalItems,
            int sectionsCount,
            int highPriorityItems,
            List<String> categories,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(
                    false, error,
                    null, List.of(),
                    0, 0, 0, List.of(),
                    "Ошибка: " + error
            );
        }

        /**
         * Проверяет, есть ли проверки.
         */
        public boolean hasItems() {
            return totalItems > 0;
        }

        /**
         * Возвращает процент высокоприоритетных проверок.
         */
        public double highPriorityPercentage() {
            return totalItems > 0 ? (double) highPriorityItems / totalItems * 100 : 0;
        }
    }
}