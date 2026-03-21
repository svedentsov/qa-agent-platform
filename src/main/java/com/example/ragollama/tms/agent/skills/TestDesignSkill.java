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

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Skill для проектирования тестов.
 * <p>
 * Создаёт детальные тест-дизайны на основе:
 * - Требований
 * - Архитектуры системы
 * - Рисков и приоритетов
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestDesignSkill implements AgentSkill<TestDesignSkill.Context, TestDesignSkill.Result> {

    public static final String NAME = "test-design";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Проектирует тесты на основе требований и архитектуры";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return designTests(context);
    }

    /**
     * Проектирует тесты через LLM.
     */
    private Mono<Result> designTests(Context context) {
        String prompt = buildPrompt(context);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(this::parseDesign)
                .map(design -> buildResult(design, context))
                .onErrorResume(e -> {
                    log.warn("Test design failed", e);
                    return Mono.just(Result.error("Design failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для проектирования.
     */
    private String buildPrompt(Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Спроектируй тесты для функциональности.\n\n");

        prompt.append("## Функциональность:\n");
        prompt.append(context.functionality()).append("\n\n");

        if (context.requirements() != null && !context.requirements().isEmpty()) {
            prompt.append("## Требования:\n");
            for (String req : context.requirements()) {
                prompt.append("- ").append(req).append("\n");
            }
            prompt.append("\n");
        }

        if (context.architecture() != null && !context.architecture().isEmpty()) {
            prompt.append("## Архитектура:\n");
            prompt.append(context.architecture()).append("\n\n");
        }

        prompt.append("## Тип тестирования: ").append(context.testType()).append("\n");
        prompt.append("## Уровень детализации: ").append(context.detailLevel()).append("\n\n");

        prompt.append("## Формат ответа (JSON):\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"testStrategy\": {\n");
        prompt.append("    \"approach\": \"Описание подхода\",\n");
        prompt.append("    \"techniques\": [\"equivalence partitioning\", \"boundary value\", ...],\n");
        prompt.append("    \"coverage\": \"Описание покрытия\"\n");
        prompt.append("  },\n");
        prompt.append("  \"testScenarios\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"id\": \"TS-001\",\n");
        prompt.append("      \"name\": \"Название сценария\",\n");
        prompt.append("      \"type\": \"positive|negative|boundary|edge\",\n");
        prompt.append("      \"priority\": \"HIGH|MEDIUM|LOW\",\n");
        prompt.append("      \"preconditions\": [\"Предусловие 1\", ...],\n");
        prompt.append("      \"steps\": [\n");
        prompt.append("        {\"step\": 1, \"action\": \"Действие\", \"expected\": \"Результат\"}\n");
        prompt.append("      ],\n");
        prompt.append("      \"data\": {\n");
        prompt.append("        \"inputs\": {\"field\": \"value\"},\n");
        prompt.append("        \"expectedOutputs\": {\"result\": \"value\"}\n");
        prompt.append("      }\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"riskAreas\": [\n");
        prompt.append("    {\"area\": \"Название\", \"risk\": \"Описание\", \"mitigation\": \"Действие\"}\n");
        prompt.append("  ],\n");
        prompt.append("  \"summary\": \"Общее описание тест-дизайна\"\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Требования к тест-дизайну:\n");
        prompt.append("1. Покрой все типы сценариев: позитивные, негативные, граничные\n");
        prompt.append("2. Используй техники тест-дизайна: equivalence partitioning, boundary value analysis\n");
        prompt.append("3. Указывай конкретные тестовые данные\n");
        prompt.append("4. Оценивай риски для каждого сценария\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит результат проектирования.
     */
    private Map<String, Object> parseDesign(String response) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Empty JSON from LLM");
                return Map.of("testScenarios", List.of());
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Failed to parse design: {}", response, e);
            return Map.of("testScenarios", List.of());
        }
    }

    /**
     * Строит финальный результат.
     */
    @SuppressWarnings("unchecked")
    private Result buildResult(Map<String, Object> design, Context context) {
        Map<String, Object> testStrategy = (Map<String, Object>) design.getOrDefault("testStrategy", Map.of());
        List<Map<String, Object>> testScenarios = (List<Map<String, Object>>) design.getOrDefault("testScenarios", List.of());
        List<Map<String, Object>> riskAreas = (List<Map<String, Object>>) design.getOrDefault("riskAreas", List.of());
        String summary = (String) design.getOrDefault("summary", "");

        // Подсчёт статистики
        long positiveCount = testScenarios.stream()
                .filter(s -> "positive".equals(s.get("type")))
                .count();
        long negativeCount = testScenarios.stream()
                .filter(s -> "negative".equals(s.get("type")))
                .count();
        long boundaryCount = testScenarios.stream()
                .filter(s -> "boundary".equals(s.get("type")) || "edge".equals(s.get("type")))
                .count();

        long highPriorityCount = testScenarios.stream()
                .filter(s -> "HIGH".equals(s.get("priority")))
                .count();

        return new Result(
                true,
                null,
                context.functionality(),
                testStrategy,
                testScenarios,
                riskAreas,
                testScenarios.size(),
                (int) positiveCount,
                (int) negativeCount,
                (int) boundaryCount,
                (int) highPriorityCount,
                riskAreas.size(),
                summary,
                generateSummary(testScenarios.size(), highPriorityCount)
        );
    }

    /**
     * Генерирует сводку.
     */
    private String generateSummary(int totalScenarios, long highPriorityCount) {
        return String.format("Спроектировано %d тест-сценариев (%d высокого приоритета)",
                totalScenarios, highPriorityCount);
    }

    // ==================== Context & Result ====================

    /**
     * Контекст проектирования тестов.
     */
    public record Context(
            String functionality,
            List<String> requirements,
            String architecture,
            String testType,
            String detailLevel,
            String projectId
    ) {
        /**
         * Создаёт контекст для функциональности.
         */
        public static Context forFunctionality(String functionality) {
            return new Context(functionality, null, null, "functional", "detailed", null);
        }

        /**
         * Создаёт контекст с требованиями.
         */
        public static Context withRequirements(String functionality, List<String> requirements) {
            return new Context(functionality, requirements, null, "functional", "detailed", null);
        }

        /**
         * Создаёт полный контекст.
         */
        public static Context full(
                String functionality,
                List<String> requirements,
                String architecture,
                String testType,
                String projectId) {
            return new Context(functionality, requirements, architecture, testType, "detailed", projectId);
        }
    }

    /**
     * Результат проектирования тестов.
     */
    public record Result(
            boolean success,
            String error,
            String functionality,
            Map<String, Object> testStrategy,
            List<Map<String, Object>> testScenarios,
            List<Map<String, Object>> riskAreas,
            int totalScenarios,
            int positiveCount,
            int negativeCount,
            int boundaryCount,
            int highPriorityCount,
            int riskAreasCount,
            String summary,
            String detailedSummary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(
                    false, error,
                    null, Map.of(), List.of(), List.of(),
                    0, 0, 0, 0, 0, 0, "", "Ошибка: " + error
            );
        }

        /**
         * Проверяет, есть ли сценарии.
         */
        public boolean hasScenarios() {
            return totalScenarios > 0;
        }

        /**
         * Проверяет баланс тестов.
         */
        public boolean isBalanced() {
            if (totalScenarios == 0) return false;
            double positiveRatio = (double) positiveCount / totalScenarios;
            return positiveRatio >= 0.3 && positiveRatio <= 0.6;
        }

        /**
         * Возвращает процент негативных тестов.
         */
        public double negativePercentage() {
            return totalScenarios > 0 ? (double) negativeCount / totalScenarios * 100 : 0;
        }
    }
}