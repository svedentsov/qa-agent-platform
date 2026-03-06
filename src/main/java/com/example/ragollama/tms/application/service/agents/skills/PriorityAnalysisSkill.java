package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.model.Priority;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Skill для анализа приоритета тест-кейса.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейса
 * - LLM для анализа критичности и влияния на бизнес
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PriorityAnalysisSkill implements AgentSkill<PriorityAnalysisSkill.Context, PriorityAnalysisSkill.Result> {

    public static final String NAME = "priority-analysis";

    private final UnifiedLlmClient llmClient;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует критичность тест-кейса и его влияние на бизнес для определения приоритета";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TestCaseLoaderTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(output -> {
                    if (!output.success()) {
                        return Mono.just(Result.error(output.error()));
                    }

                    TestCase testCase = output.testCase();
                    return analyzePriority(testCase, context);
                });
    }

    /**
     * Анализирует приоритет тест-кейса через LLM.
     */
    private Mono<Result> analyzePriority(TestCase testCase, Context context) {
        String prompt = buildPriorityPrompt(testCase, context);

        return llmClient.call(prompt)
                .map(this::parsePriorityResult)
                .map(analysis -> buildResult(testCase, analysis))
                .onErrorResume(e -> {
                    log.warn("Priority analysis failed for test case {}", testCase.getId(), e);
                    return Mono.just(Result.error("Priority analysis failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для анализа приоритета.
     */
    private String buildPriorityPrompt(TestCase testCase, Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - проанализировать критичность тест-кейса.\n\n");

        prompt.append("## Тест-кейс:\n");
        prompt.append("- ID: ").append(testCase.getId()).append("\n");
        prompt.append("- Название: ").append(safeStr(testCase.getTitle())).append("\n");
        prompt.append("- Тип: ").append(testCase.getType()).append("\n");
        prompt.append("- Текущий приоритет: ").append(testCase.getPriority()).append("\n");
        prompt.append("- Описание: ").append(safeStr(testCase.getDescription())).append("\n");
        prompt.append("- Предусловия: ").append(safeStr(testCase.getPreconditions())).append("\n");
        prompt.append("- Ожидаемый результат: ").append(safeStr(testCase.getExpectedResult())).append("\n\n");

        if (context.projectContext() != null && !context.projectContext().isEmpty()) {
            prompt.append("## Контекст проекта:\n");
            prompt.append(context.projectContext()).append("\n\n");
        }

        prompt.append("## Задача:\n");
        prompt.append("Проанализируй критичность тест-кейса и верни JSON:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"contentScore\": 0.7,\n");
        prompt.append("  \"businessImpact\": \"Описание влияния на бизнес\",\n");
        prompt.append("  \"riskFactors\": [\"риск 1\", \"риск 2\"],\n");
        prompt.append("  \"suggestedPriority\": \"HIGH|MEDIUM|LOW|CRITICAL\",\n");
        prompt.append("  \"reasoning\": \"Обоснование предложенного приоритета\",\n");
        prompt.append("  \"automationPotential\": 0.8,\n");
        prompt.append("  \"executionFrequency\": \"DAILY|WEEKLY|PER_RELEASE|RARELY\"\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("### Шкала contentScore:\n");
        prompt.append("- 0.9-1.0: Критически важная (авторизация, платежи, безопасность)\n");
        prompt.append("- 0.7-0.9: Важная (основной функционал, интеграции)\n");
        prompt.append("- 0.5-0.7: Средняя (дополнительный функционал)\n");
        prompt.append("- 0.3-0.5: Низкая (косметика, второстепенные функции)\n");
        prompt.append("- 0.0-0.3: Минимальная (специфические сценарии)\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит результат анализа приоритета.
     */
    private Map<String, Object> parsePriorityResult(String response) {
        Map<String, Object> result = new HashMap<>();

        try {
            String json = response;
            if (json.contains("```json")) {
                json = json.substring(json.indexOf("```json") + 7, json.lastIndexOf("```"));
            } else if (json.contains("```")) {
                json = json.substring(json.indexOf("```") + 3, json.lastIndexOf("```"));
            }

            result.put("contentScore", extractDouble(json, "contentScore", 0.5));
            result.put("businessImpact", extractString(json, "businessImpact", ""));
            result.put("suggestedPriority", extractString(json, "suggestedPriority", "MEDIUM"));
            result.put("reasoning", extractString(json, "reasoning", ""));
            result.put("automationPotential", extractDouble(json, "automationPotential", 0.5));
            result.put("executionFrequency", extractString(json, "executionFrequency", "PER_RELEASE"));

        } catch (Exception e) {
            log.warn("Failed to parse priority result", e);
            result.put("contentScore", 0.5);
            result.put("error", e.getMessage());
        }

        return result;
    }

    /**
     * Строит финальный результат.
     */
    private Result buildResult(TestCase testCase, Map<String, Object> analysis) {
        double contentScore = (double) analysis.getOrDefault("contentScore", 0.5);
        String suggestedPriority = (String) analysis.getOrDefault("suggestedPriority", "MEDIUM");

        return new Result(
                true,
                null,
                testCase.getId(),
                testCase.getTitle(),
                testCase.getPriority(),
                determinePriority(suggestedPriority),
                contentScore,
                (String) analysis.getOrDefault("businessImpact", ""),
                (String) analysis.getOrDefault("reasoning", ""),
                (double) analysis.getOrDefault("automationPotential", 0.5),
                analysis
        );
    }

    /**
     * Определяет приоритет из строки.
     */
    private Priority determinePriority(String priorityStr) {
        try {
            return Priority.valueOf(priorityStr.toUpperCase());
        } catch (Exception e) {
            return Priority.MEDIUM;
        }
    }

    private String safeStr(Object value) {
        return value != null ? value.toString() : "Не указано";
    }

    private double extractDouble(String json, String key, double defaultValue) {
        try {
            String pattern = "\"" + key + "\":";
            int start = json.indexOf(pattern);
            if (start < 0) return defaultValue;
            start += pattern.length();
            while (start < json.length() && (json.charAt(start) == ' ' || json.charAt(start) == '\n')) {
                start++;
            }
            int end = start;
            while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '.')) {
                end++;
            }
            return Double.parseDouble(json.substring(start, end));
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private String extractString(String json, String key, String defaultValue) {
        try {
            String pattern = "\"" + key + "\":";
            int start = json.indexOf(pattern);
            if (start < 0) return defaultValue;
            start = json.indexOf("\"", start + pattern.length());
            if (start < 0) return defaultValue;
            start++;
            int end = json.indexOf("\"", start);
            if (end < 0) return defaultValue;
            return json.substring(start, end);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    // ==================== Context & Result ====================

    /**
     * Контекст анализа приоритета.
     */
    public record Context(
            UUID testCaseId,
            String projectContext,
            boolean considerHistory
    ) {
        public static Context forTestCase(UUID testCaseId) {
            return new Context(testCaseId, null, false);
        }

        public static Context withProjectContext(UUID testCaseId, String projectContext) {
            return new Context(testCaseId, projectContext, false);
        }
    }

    /**
     * Результат анализа приоритета.
     */
    public record Result(
            boolean success,
            String error,
            UUID testCaseId,
            String testCaseTitle,
            Priority currentPriority,
            Priority suggestedPriority,
            double contentScore,
            String businessImpact,
            String reasoning,
            double automationPotential,
            Map<String, Object> details
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, null, null, null, 0, "", "", 0, Map.of());
        }

        public boolean priorityChanged() {
            return currentPriority != suggestedPriority;
        }

        public boolean isHighPriority() {
            return suggestedPriority == Priority.HIGH;
        }

        public boolean isAutomatable() {
            return automationPotential >= 0.7;
        }
    }
}