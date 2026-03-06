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
 * Skill для трассировки требований к тест-кейсам.
 * 
 * Анализирует:
 * - Покрытие требований тестами
 * - Связи между требованиями и тестами
 * - Пробелы в покрытии
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RequirementTracingSkill implements AgentSkill<RequirementTracingSkill.Context, RequirementTracingSkill.Result> {

    public static final String NAME = "requirement-tracing";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Трассирует требования к тест-кейсам и находит пробелы в покрытии";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return traceRequirements(context);
    }

    /**
     * Трассирует требования через LLM.
     */
    private Mono<Result> traceRequirements(Context context) {
        String prompt = buildPrompt(context);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(this::parseTracing)
                .map(tracing -> buildResult(tracing, context))
                .onErrorResume(e -> {
                    log.warn("Requirement tracing failed", e);
                    return Mono.just(Result.error("Tracing failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для трассировки.
     */
    private String buildPrompt(Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Выполни трассировку требований к тест-кейсам.\n\n");

        prompt.append("## Требования:\n");
        for (Map<String, Object> req : context.requirements()) {
            prompt.append("- **").append(req.getOrDefault("id", "?")).append("**: ");
            prompt.append(req.getOrDefault("description", "")).append("\n");
        }
        prompt.append("\n");

        prompt.append("## Тест-кейсы:\n");
        for (Map<String, Object> tc : context.testCases()) {
            prompt.append("- **").append(tc.getOrDefault("id", "?")).append("**: ");
            prompt.append(tc.getOrDefault("title", "")).append("\n");
            if (tc.containsKey("description")) {
                prompt.append("  ").append(tc.get("description")).append("\n");
            }
        }
        prompt.append("\n");

        prompt.append("## Формат ответа (JSON):\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"traceabilityMatrix\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"requirementId\": \"REQ-001\",\n");
        prompt.append("      \"testCaseIds\": [\"TC-001\", \"TC-002\"],\n");
        prompt.append("      \"coverage\": \"full|partial|none\",\n");
        prompt.append("      \"confidence\": 0.95\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"gaps\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"requirementId\": \"REQ-003\",\n");
        prompt.append("      \"reason\": \"Нет тестов для проверки требования\",\n");
        prompt.append("      \"suggestedTests\": [\"Описание предлагаемого теста\"]\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"orphanTests\": [\"TC-010\"],\n");
        prompt.append("  \"coverage\": {\n");
        prompt.append("    \"total\": 100,\n");
        prompt.append("    \"covered\": 85,\n");
        prompt.append("    \"percentage\": 85.0\n");
        prompt.append("  },\n");
        prompt.append("  \"summary\": \"Общая оценка покрытия\"\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Требования к трассировке:\n");
        prompt.append("1. Определи, какие тесты проверяют какие требования\n");
        prompt.append("2. Найди требования без тестов (gaps)\n");
        prompt.append("3. Найди тесты без связанных требований (orphan tests)\n");
        prompt.append("4. Оцени полноту покрытия каждого требования\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит результат трассировки.
     */
    private Map<String, Object> parseTracing(String response) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Empty JSON from LLM");
                return Map.of("traceabilityMatrix", List.of(), "gaps", List.of());
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            log.error("Failed to parse tracing: {}", response, e);
            return Map.of("traceabilityMatrix", List.of(), "gaps", List.of());
        }
    }

    /**
     * Строит финальный результат.
     */
    @SuppressWarnings("unchecked")
    private Result buildResult(Map<String, Object> tracing, Context context) {
        List<Map<String, Object>> traceabilityMatrix = (List<Map<String, Object>>) tracing.getOrDefault("traceabilityMatrix", List.of());
        List<Map<String, Object>> gaps = (List<Map<String, Object>>) tracing.getOrDefault("gaps", List.of());
        List<String> orphanTests = (List<String>) tracing.getOrDefault("orphanTests", List.of());
        Map<String, Object> coverage = (Map<String, Object>) tracing.getOrDefault("coverage", Map.of());
        String summary = (String) tracing.getOrDefault("summary", "");

        // Расчёт метрик покрытия
        int totalRequirements = context.requirements().size();
        int coveredRequirements = totalRequirements - gaps.size();
        double coveragePercentage = totalRequirements > 0 
                ? (double) coveredRequirements / totalRequirements * 100 
                : 0;

        // Подсчёт полноты покрытия
        long fullCoverageCount = traceabilityMatrix.stream()
                .filter(t -> "full".equals(t.get("coverage")))
                .count();
        long partialCoverageCount = traceabilityMatrix.stream()
                .filter(t -> "partial".equals(t.get("coverage")))
                .count();

        return new Result(
                true,
                null,
                context.projectId(),
                traceabilityMatrix,
                gaps,
                orphanTests,
                totalRequirements,
                coveredRequirements,
                coveragePercentage,
                (int) fullCoverageCount,
                (int) partialCoverageCount,
                orphanTests.size(),
                summary,
                generateSummary(coveragePercentage, gaps.size(), orphanTests.size())
        );
    }

    /**
     * Генерирует сводку.
     */
    private String generateSummary(double coverage, int gaps, int orphans) {
        return String.format("Покрытие: %.1f%%, %d пробелов, %d сиротских тестов", coverage, gaps, orphans);
    }

    // ==================== Context & Result ====================

    /**
     * Контекст трассировки.
     */
    public record Context(
            String projectId,
            List<Map<String, Object>> requirements,
            List<Map<String, Object>> testCases,
            boolean includeSuggestions
    ) {
        /**
         * Создаёт контекст для трассировки.
         */
        public static Context of(
                String projectId,
                List<Map<String, Object>> requirements,
                List<Map<String, Object>> testCases) {
            return new Context(projectId, requirements, testCases, true);
        }

        /**
         * Создаёт контекст без предложений.
         */
        public static Context withoutSuggestions(
                String projectId,
                List<Map<String, Object>> requirements,
                List<Map<String, Object>> testCases) {
            return new Context(projectId, requirements, testCases, false);
        }
    }

    /**
     * Результат трассировки.
     */
    public record Result(
            boolean success,
            String error,
            String projectId,
            List<Map<String, Object>> traceabilityMatrix,
            List<Map<String, Object>> gaps,
            List<String> orphanTests,
            int totalRequirements,
            int coveredRequirements,
            double coveragePercentage,
            int fullCoverageCount,
            int partialCoverageCount,
            int orphanTestsCount,
            String summary,
            String detailedSummary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(
                    false, error,
                    null, List.of(), List.of(), List.of(),
                    0, 0, 0, 0, 0, 0, "", "Ошибка: " + error
            );
        }

        /**
         * Проверяет, есть ли пробелы в покрытии.
         */
        public boolean hasGaps() {
            return !gaps.isEmpty();
        }

        /**
         * Проверяет, есть ли сиротские тесты.
         */
        public boolean hasOrphanTests() {
            return !orphanTests.isEmpty();
        }

        /**
         * Проверяет хорошее покрытие.
         */
        public boolean isGoodCoverage() {
            return coveragePercentage >= 80.0;
        }

        /**
         * Возвращает требования с неполным покрытием.
         */
        public int partialCoverageRequirements() {
            return totalRequirements - coveredRequirements - (totalRequirements - fullCoverageCount - partialCoverageCount);
        }
    }
}