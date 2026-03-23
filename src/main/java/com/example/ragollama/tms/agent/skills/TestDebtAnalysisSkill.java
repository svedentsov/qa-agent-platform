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
 * Skill для анализа тестового технического долга.
 * <p>
 * Анализирует:
 * - Покрытие тестами
 * - Качество существующих тестов
 * - Пробелы в тестировании
 * - Приоритеты устранения долга
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestDebtAnalysisSkill implements AgentSkill<TestDebtAnalysisSkill.Context> {

    public static final String NAME = "test-debt-analysis";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует тестовый технический долг и предлагает приоритеты устранения";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return analyzeDebt(context);
    }

    /**
     * Анализирует техдолг через LLM.
     */
    private Mono<AgentSkillResult> analyzeDebt(Context context) {
        String prompt = buildPrompt(context);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(this::parseAnalysis)
                .map(analysis -> buildResult(analysis, context))
                .onErrorResume(e -> {
                    log.warn("Test debt analysis failed", e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Analysis failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для анализа.
     */
    private String buildPrompt(Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Проанализируй тестовый технический долг.\n\n");

        prompt.append("## Проект:\n");
        prompt.append("**Название:** ").append(context.projectName()).append("\n");
        if (context.projectDescription() != null) {
            prompt.append("**Описание:** ").append(context.projectDescription()).append("\n");
        }
        prompt.append("\n");

        prompt.append("## Метрики:\n");
        prompt.append("- Всего тест-кейсов: ").append(context.totalTestCases()).append("\n");
        prompt.append("- Покрытие кода: ").append(String.format("%.1f%%", context.codeCoverage() * 100)).append("\n");
        prompt.append("- Устаревших тестов: ").append(context.outdatedTests()).append("\n");
        prompt.append("- Flaky тестов: ").append(context.flakyTests()).append("\n");
        prompt.append("- Пропущенных тестов: ").append(context.skippedTests()).append("\n\n");

        if (context.knownGaps() != null && !context.knownGaps().isEmpty()) {
            prompt.append("## Известные пробелы:\n");
            for (String gap : context.knownGaps()) {
                prompt.append("- ").append(gap).append("\n");
            }
            prompt.append("\n");
        }

        prompt.append("## Формат ответа (JSON):\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"debtScore\": 75,\n");
        prompt.append("  \"debtLevel\": \"HIGH|MEDIUM|LOW\",\n");
        prompt.append("  \"categories\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"name\": \"coverage\",\n");
        prompt.append("      \"score\": 60,\n");
        prompt.append("      \"issues\": [\"Нет тестов для модуля X\", ...],\n");
        prompt.append("      \"recommendations\": [\"Добавить интеграционные тесты\", ...]\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"priorities\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"priority\": 1,\n");
        prompt.append("      \"action\": \"Добавить smoke-тесты для критических путей\",\n");
        prompt.append("      \"impact\": \"HIGH\",\n");
        prompt.append("      \"effort\": \"MEDIUM\"\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"summary\": \"Общая оценка техдолга\"\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит результат анализа.
     */
    private Map<String, Object> parseAnalysis(String response) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Empty JSON from LLM");
                return Map.of("debtScore", 0, "debtLevel", "UNKNOWN");
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Failed to parse analysis: {}", response, e);
            return Map.of("debtScore", 0, "debtLevel", "UNKNOWN");
        }
    }

    /**
     * Строит финальный результат.
     */
    @SuppressWarnings("unchecked")
    private AgentSkillResult buildResult(Map<String, Object> analysis, Context context) {
        int debtScore = analysis.containsKey("debtScore")
                ? ((Number) analysis.get("debtScore")).intValue()
                : 0;
        String debtLevel = (String) analysis.getOrDefault("debtLevel", "UNKNOWN");
        List<Map<String, Object>> categories = (List<Map<String, Object>>) analysis.getOrDefault("categories", List.of());
        List<Map<String, Object>> priorities = (List<Map<String, Object>>) analysis.getOrDefault("priorities", List.of());
        String summary = (String) analysis.getOrDefault("summary", "");

        // Расчёт дополнительных метрик
        int totalIssues = categories.stream()
                .mapToInt(c -> {
                    List<String> issues = (List<String>) c.getOrDefault("issues", List.of());
                    return issues.size();
                })
                .sum();

        long highImpactCount = priorities.stream()
                .filter(p -> "HIGH".equals(p.get("impact")))
                .count();

        return AgentSkillResult.success(NAME, Map.of(
                "projectId", context.projectId(),
                "debtScore", debtScore,
                "debtLevel", debtLevel,
                "categories", categories,
                "priorities", priorities,
                "totalIssues", totalIssues,
                "highImpactIssues", (int) highImpactCount,
                "summary", summary,
                "detailedSummary", generateSummary(debtScore, debtLevel, totalIssues)
        ));
    }

    /**
     * Генерирует сводку.
     */
    private String generateSummary(int debtScore, String debtLevel, int totalIssues) {
        return String.format("Техдолг: %d/100 (%s), %d проблем", debtScore, debtLevel, totalIssues);
    }

    // ==================== Context & Result ====================

    /**
     * Контекст анализа техдолга.
     */
    public record Context(
            String projectId,
            String projectName,
            String projectDescription,
            int totalTestCases,
            double codeCoverage,
            int outdatedTests,
            int flakyTests,
            int skippedTests,
            List<String> knownGaps
    ) {
        /**
         * Создаёт минимальный контекст.
         */
        public static Context forProject(String projectId, String projectName) {
            return new Context(projectId, projectName, null, 0, 0.0, 0, 0, 0, null);
        }

        /**
         * Создаёт контекст с метриками.
         */
        public static Context withMetrics(
                String projectId,
                String projectName,
                int totalTestCases,
                double codeCoverage) {
            return new Context(projectId, projectName, null, totalTestCases, codeCoverage, 0, 0, 0, null);
        }

        /**
         * Создаёт полный контекст.
         */
        public static Context full(
                String projectId,
                String projectName,
                String projectDescription,
                int totalTestCases,
                double codeCoverage,
                int outdatedTests,
                int flakyTests,
                int skippedTests,
                List<String> knownGaps) {
            return new Context(projectId, projectName, projectDescription, totalTestCases,
                    codeCoverage, outdatedTests, flakyTests, skippedTests, knownGaps);
        }
    }

}
