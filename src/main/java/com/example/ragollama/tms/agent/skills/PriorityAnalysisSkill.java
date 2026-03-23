package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.agent.support.TestCaseParsingUtil;
import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.agent.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.Priority;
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
public class PriorityAnalysisSkill implements AgentSkill<PriorityAnalysisSkill.Context> {

    public static final String NAME = "priority-analysis";

    private final UnifiedLlmClient llmClient;
    private final JsonExtractorUtil jsonExtractorUtil;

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
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "Missing required tools: " + missing));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(output -> {
                    if (!output.success()) {
                        return Mono.just(AgentSkillResult.failure(NAME, output.error()));
                    }

                    TestCase testCase = output.testCase();
                    return analyzePriority(testCase, context);
                });
    }

    /**
     * Анализирует приоритет тест-кейса через LLM.
     */
    private Mono<AgentSkillResult> analyzePriority(TestCase testCase, Context context) {
        String prompt = buildPriorityPrompt(testCase, context);

        return llmClient.call(prompt)
                .map(this::parsePriorityResult)
                .map(analysis -> buildResult(testCase, analysis))
                .onErrorResume(e -> {
                    log.warn("Priority analysis failed for test case {}", testCase.getId(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Priority analysis failed: " + e.getMessage()));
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
            String json = jsonExtractorUtil.extractJsonBlock(response);
            if (json.isEmpty()) {
                json = response;
            }

            result.put("contentScore", jsonExtractorUtil.extractDouble(json, "contentScore", 0.5));
            result.put("businessImpact", jsonExtractorUtil.extractString(json, "businessImpact", ""));
            result.put("suggestedPriority", jsonExtractorUtil.extractString(json, "suggestedPriority", "MEDIUM"));
            result.put("reasoning", jsonExtractorUtil.extractString(json, "reasoning", ""));
            result.put("automationPotential", jsonExtractorUtil.extractDouble(json, "automationPotential", 0.5));
            result.put("executionFrequency", jsonExtractorUtil.extractString(json, "executionFrequency", "PER_RELEASE"));

        } catch (Exception e) {
            log.warn("Ошибка парсинга результата анализа приоритета", e);
            result.put("contentScore", 0.5);
            result.put("error", e.getMessage());
        }

        return result;
    }

    /**
     * Строит финальный результат.
     */
    private AgentSkillResult buildResult(TestCase testCase, Map<String, Object> analysis) {
        double contentScore = (double) analysis.getOrDefault("contentScore", 0.5);
        String suggestedPriority = (String) analysis.getOrDefault("suggestedPriority", "MEDIUM");

        return AgentSkillResult.success(NAME, Map.of(
                "testCaseId", testCase.getId(),
                "testCaseTitle", testCase.getTitle(),
                "currentPriority", testCase.getPriority(),
                "suggestedPriority", TestCaseParsingUtil.parsePriority(suggestedPriority),
                "contentScore", contentScore,
                "businessImpact", analysis.getOrDefault("businessImpact", ""),
                "reasoning", analysis.getOrDefault("reasoning", ""),
                "automationPotential", analysis.getOrDefault("automationPotential", 0.5),
                "details", analysis
        ));
    }

    private String safeStr(Object value) {
        return value != null ? value.toString() : "Не указано";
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

}