package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.agent.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для AI-ревью тест-кейсов.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейса
 * - LLM для анализа качества
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReviewSkill implements AgentSkill<ReviewSkill.Context> {

    public static final String NAME = "review";

    private final UnifiedLlmClient llmClient;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Выполняет AI-ревью тест-кейса: оценивает качество, находит проблемы и даёт рекомендации";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME);
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        // Проверяем наличие необходимых инструментов
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "Missing required tools: " + missing));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        // Загружаем тест-кейс
        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(output -> {
                    if (!output.success()) {
                        return Mono.just(AgentSkillResult.failure(NAME, output.error()));
                    }

                    TestCase testCase = output.testCase();
                    return performReview(testCase, context);
                });
    }

    /**
     * Выполняет ревью тест-кейса через LLM.
     */
    private Mono<AgentSkillResult> performReview(TestCase testCase, Context context) {
        String prompt = buildReviewPrompt(testCase, context);

        return llmClient.call(prompt)
                .map(this::parseReviewResult)
                .map(review -> buildResult(testCase, review))
                .onErrorResume(e -> {
                    log.warn("Review failed for test case {}", testCase.getId(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Review failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для ревью.
     */
    private String buildReviewPrompt(TestCase testCase, Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - выполнить ревью тест-кейса.\n\n");

        prompt.append("## Тест-кейс:\n");
        prompt.append("- ID: ").append(testCase.getId()).append("\n");
        prompt.append("- Название: ").append(safeStr(testCase.getTitle())).append("\n");
        prompt.append("- Тип: ").append(testCase.getType()).append("\n");
        prompt.append("- Приоритет: ").append(testCase.getPriority()).append("\n");
        prompt.append("- Статус: ").append(testCase.getStatus()).append("\n");
        prompt.append("- Описание: ").append(safeStr(testCase.getDescription())).append("\n");
        prompt.append("- Предусловия: ").append(safeStr(testCase.getPreconditions())).append("\n");
        prompt.append("- Шаги: ").append(formatSteps(testCase.getStepsJson())).append("\n");
        prompt.append("- Ожидаемый результат: ").append(safeStr(testCase.getExpectedResult())).append("\n\n");

        if (context.requirements() != null && !context.requirements().isEmpty()) {
            prompt.append("## Исходные требования:\n");
            prompt.append(context.requirements()).append("\n\n");
        }

        prompt.append("## Задача:\n");
        prompt.append("Выполни ревью тест-кейса и верни JSON:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"qualityScore\": 85,\n");
        prompt.append("  \"overallAssessment\": \"Общая оценка качества\",\n");
        prompt.append("  \"strengths\": [\"Сильные стороны\"],\n");
        prompt.append("  \"issues\": [\n");
        prompt.append("    {\n");
        prompt.append("      \"severity\": \"CRITICAL|HIGH|MEDIUM|LOW\",\n");
        prompt.append("      \"type\": \"MISSING_STEP|UNCLEAR_DESCRIPTION|WRONG_EXPECTATION|INCOMPLETE|REDUNDANT\",\n");
        prompt.append("      \"description\": \"Описание проблемы\",\n");
        prompt.append("      \"suggestion\": \"Предложение по исправлению\"\n");
        prompt.append("    }\n");
        prompt.append("  ],\n");
        prompt.append("  \"issuesCount\": 3,\n");
        prompt.append("  \"criticalIssuesCount\": 0,\n");
        prompt.append("  \"recommendations\": [\"Рекомендации по улучшению\"],\n");
        prompt.append("  \"completeness\": {\n");
        prompt.append("    \"hasPreconditions\": true,\n");
        prompt.append("    \"hasSteps\": true,\n");
        prompt.append("    \"hasExpectedResult\": true,\n");
        prompt.append("    \"stepsAreClear\": true\n");
        prompt.append("  },\n");
        prompt.append("  \"testCoverage\": {\n");
        prompt.append("    \"coversHappyPath\": true,\n");
        prompt.append("    \"coversEdgeCases\": false,\n");
        prompt.append("    \"coversNegativeScenarios\": true\n");
        prompt.append("  }\n");
        prompt.append("}\n");
        prompt.append("```\n\n");
        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит результат ревью из LLM ответа.
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> parseReviewResult(String response) {
        Map<String, Object> result = new HashMap<>();

        try {
            String json = jsonExtractorUtil.extractJsonBlock(response);
            if (json.isEmpty()) {
                json = response;
            }

            result.put("qualityScore", jsonExtractorUtil.extractInt(json, "qualityScore", 0));
            result.put("overallAssessment", jsonExtractorUtil.extractString(json, "overallAssessment", ""));
            result.put("issuesCount", jsonExtractorUtil.extractInt(json, "issuesCount", 0));
            result.put("criticalIssuesCount", jsonExtractorUtil.extractInt(json, "criticalIssuesCount", 0));

            int score = (int) result.get("qualityScore");
            result.put("qualityCategory", determineQualityCategory(score));

        } catch (Exception e) {
            log.warn("Ошибка парсинга результата ревью", e);
            result.put("qualityScore", 0);
            result.put("error", e.getMessage());
        }

        return result;
    }

    /**
     * Строит финальный результат.
     */
    private AgentSkillResult buildResult(TestCase testCase, Map<String, Object> review) {
        return AgentSkillResult.success(NAME, Map.of(
                "testCaseId", testCase.getId(),
                "testCaseTitle", testCase.getTitle(),
                "qualityScore", review.getOrDefault("qualityScore", 0),
                "qualityCategory", review.getOrDefault("qualityCategory", "NEEDS_WORK"),
                "overallAssessment", review.getOrDefault("overallAssessment", ""),
                "details", review,
                "recommendations", generateRecommendations(review)
        ));
    }

    /**
     * Определяет категорию качества.
     */
    private String determineQualityCategory(int score) {
        if (score >= 90) return "EXCELLENT";
        if (score >= 70) return "GOOD";
        if (score >= 50) return "NEEDS_WORK";
        return "POOR";
    }

    /**
     * Генерирует рекомендации на основе ревью.
     */
    private List<String> generateRecommendations(Map<String, Object> review) {
        List<String> recommendations = new ArrayList<>();

        int score = (int) review.getOrDefault("qualityScore", 0);
        int criticalIssues = (int) review.getOrDefault("criticalIssuesCount", 0);

        if (criticalIssues > 0) {
            recommendations.add("Критические проблемы требуют немедленного исправления");
        }
        if (score < 50) {
            recommendations.add("Тест-кейс требует существенной доработки");
        } else if (score < 70) {
            recommendations.add("Рекомендуется улучшить качество тест-кейса");
        }

        return recommendations;
    }

    private String safeStr(Object value) {
        return value != null ? value.toString() : "Не указано";
    }

    private String formatSteps(Object stepsJson) {
        if (stepsJson == null) return "Не указаны";
        return stepsJson.toString();
    }

    // ==================== Context ====================

    /**
     * Контекст выполнения ревью.
     */
    public record Context(
            UUID testCaseId,
            String requirements,
            boolean detailedAnalysis
    ) {
        public static Context forTestCase(UUID testCaseId) {
            return new Context(testCaseId, null, false);
        }

        public static Context withRequirements(UUID testCaseId, String requirements) {
            return new Context(testCaseId, requirements, false);
        }

        public static Context detailed(UUID testCaseId) {
            return new Context(testCaseId, null, true);
        }
    }
}
