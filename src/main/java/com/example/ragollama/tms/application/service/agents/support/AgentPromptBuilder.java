package com.example.ragollama.tms.application.service.agents.support;

import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.tms.domain.entity.TestCase;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * Унифицированный построитель промптов для AI-агентов.
 * Централизует логику формирования промптов для LLM.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentPromptBuilder {

    private final PromptService promptService;

    // ==================== TestCase Analysis Prompts ====================

    /**
     * Строит промпт для анализа тест-кейса.
     *
     * @param testCase   тест-кейс для анализа
     * @param task       описание задачи
     * @param jsonFormat ожидаемый JSON формат ответа
     * @return сформированный промпт
     */
    public String buildTestCaseAnalysisPrompt(
            TestCase testCase,
            String task,
            String jsonFormat) {
        return buildTestCaseAnalysisPrompt(
                testCase.getTitle(),
                testCase.getDescription(),
                testCase.getPreconditions(),
                testCase.getExpectedResult(),
                testCase.getStepsJson() != null ? testCase.getStepsJson().asString() : null,
                task,
                jsonFormat
        );
    }

    /**
     * Строит промпт для анализа тест-кейса с явными параметрами.
     */
    public String buildTestCaseAnalysisPrompt(
            String title,
            String description,
            String preconditions,
            String expectedResult,
            String steps,
            String task,
            String jsonFormat) {

        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - ").append(task).append("\n\n");
        prompt.append("## Тест-кейс\n");
        prompt.append("**Название:** ").append(safeStr(title)).append("\n");
        prompt.append("**Описание:** ").append(safeStr(description)).append("\n");
        prompt.append("**Предусловия:** ").append(safeStr(preconditions)).append("\n");
        prompt.append("**Ожидаемый результат:** ").append(safeStr(expectedResult)).append("\n");

        if (steps != null && !steps.isBlank()) {
            prompt.append("**Шаги:** ").append(steps).append("\n");
        }

        appendJsonFormat(prompt, jsonFormat);

        return prompt.toString();
    }

    // ==================== TestCases List Analysis Prompts ====================

    /**
     * Строит промпт для анализа списка тест-кейсов.
     *
     * @param testCasesSummary сводка тест-кейсов
     * @param task             описание задачи
     * @param jsonFormat       ожидаемый JSON формат ответа
     * @return сформированный промпт
     */
    public String buildTestCasesListPrompt(
            String testCasesSummary,
            String task,
            String jsonFormat) {

        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - ").append(task).append("\n\n");
        prompt.append("## Тест-кейсы:\n");
        prompt.append(testCasesSummary).append("\n\n");

        appendJsonFormat(prompt, jsonFormat);

        return prompt.toString();
    }

    // ==================== Project Analysis Prompts ====================

    /**
     * Строит промпт для анализа проекта.
     *
     * @param projectName      название проекта
     * @param statistics       статистика проекта
     * @param testCasesSummary сводка тест-кейсов
     * @param task             описание задачи
     * @param jsonFormat       ожидаемый JSON формат ответа
     * @return сформированный промпт
     */
    public String buildProjectAnalysisPrompt(
            String projectName,
            Map<String, Object> statistics,
            String testCasesSummary,
            String task,
            String jsonFormat) {

        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - ").append(task).append("\n\n");
        prompt.append("## Проект: ").append(safeStr(projectName)).append("\n\n");

        prompt.append("## Статистика:\n");
        if (statistics != null) {
            statistics.forEach((key, value) ->
                    prompt.append("- ").append(formatStatKey(key)).append(": ").append(value).append("\n"));
        }

        prompt.append("\n## Примеры тест-кейсов:\n");
        prompt.append(testCasesSummary).append("\n\n");

        appendJsonFormat(prompt, jsonFormat);

        return prompt.toString();
    }

    // ==================== Similarity Analysis Prompts ====================

    /**
     * Строит промпт для анализа сходства тест-кейсов.
     *
     * @param sourceTestCase исходный тест-кейс
     * @param candidates     кандидаты на сравнение
     * @return сформированный промпт
     */
    public String buildSimilarityPrompt(
            TestCase sourceTestCase,
            String candidates) {

        StringBuilder prompt = new StringBuilder();
        prompt.append("Проанализируй сходство тест-кейса с другими тест-кейсами:\n\n");
        prompt.append("## Исходный тест-кейс\n");
        prompt.append("**Название:** ").append(sourceTestCase.getTitle()).append("\n");
        prompt.append("**Описание:** ").append(safeStr(sourceTestCase.getDescription())).append("\n\n");

        prompt.append("## Кандидаты на сходство\n");
        prompt.append(candidates).append("\n\n");

        prompt.append("## Задача\n");
        prompt.append("Для каждого кандидата укажи, является ли он:\n");
        prompt.append("- DUPLICATE - точный дубликат\n");
        prompt.append("- SIMILAR - семантически похожий\n");
        prompt.append("- RELATED - связанный по функциональности\n");
        prompt.append("- DIFFERENT - разные тест-кейсы\n\n");

        String jsonFormat = """
                [
                  {"index": 1, "relation": "DUPLICATE|SIMILAR|RELATED|DIFFERENT", "reason": "причина"}
                ]
                """;

        appendJsonFormat(prompt, jsonFormat);

        return prompt.toString();
    }

    // ==================== Priority Analysis Prompts ====================

    /**
     * Строит промпт для анализа приоритета тест-кейса.
     *
     * @param testCase тест-кейс для анализа
     * @return сформированный промпт
     */
    public String buildPriorityAnalysisPrompt(TestCase testCase) {
        return """
                Проанализируй критичность тест-кейса и его влияние на бизнес:
                
                ## Тест-кейс
                **Название:** %s
                **Описание:** %s
                **Тип:** %s
                **Текущий приоритет:** %s
                **Предусловия:** %s
                **Ожидаемый результат:** %s
                
                ## Задача
                Оцени следующие аспекты (от 0 до 1):
                
                1. **contentScore** - Критичность тестируемой функциональности:
                   - 0.9-1.0: Критически важная (авторизация, платежи, безопасность)
                   - 0.7-0.9: Важная (основной функционал, интеграции)
                   - 0.5-0.7: Средняя (дополнительный функционал)
                   - 0.3-0.5: Низкая (косметика, второстепенные функции)
                   - 0.0-0.3: Минимальная (специфические сценарии)
                
                2. **businessImpact** - Влияние на бизнес
                
                3. **riskFactors** - Факторы риска
                
                Ответ в формате JSON:
                ```json
                {
                  "contentScore": 0.7,
                  "businessImpact": "Описание влияния",
                  "riskFactors": ["риск 1", "риск 2"]
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(
                testCase.getTitle(),
                safeStr(testCase.getDescription()),
                testCase.getType(),
                testCase.getPriority() != null ? testCase.getPriority().name() : "MEDIUM",
                safeStr(testCase.getPreconditions()),
                safeStr(testCase.getExpectedResult())
        );
    }

    // ==================== Review Prompt ====================

    /**
     * Строит промпт для ревью тест-кейса.
     *
     * @param testCase тест-кейс для ревью
     * @return сформированный промпт
     */
    public String buildReviewPrompt(TestCase testCase) {
        return """
                Ты - эксперт по тестированию ПО. Твоя задача - выполнить ревью тест-кейса.
                
                ## Тест-кейс:
                - ID: %s
                - Название: %s
                - Тип: %s
                - Приоритет: %s
                - Статус: %s
                - Описание: %s
                - Предусловия: %s
                - Шаги: %s
                - Ожидаемый результат: %s
                
                ## Задача:
                Выполни ревью тест-кейса и верни JSON:
                ```json
                {
                  "qualityScore": 85,
                  "overallAssessment": "Общая оценка качества",
                  "strengths": ["Сильные стороны"],
                  "issues": [
                    {
                      "severity": "CRITICAL|HIGH|MEDIUM|LOW",
                      "type": "MISSING_STEP|UNCLEAR_DESCRIPTION|WRONG_EXPECTATION|INCOMPLETE|REDUNDANT",
                      "description": "Описание проблемы",
                      "suggestion": "Предложение по исправлению"
                    }
                  ],
                  "issuesCount": 3,
                  "criticalIssuesCount": 0,
                  "recommendations": ["Рекомендации по улучшению"],
                  "completeness": {
                    "hasPreconditions": true,
                    "hasSteps": true,
                    "hasExpectedResult": true,
                    "stepsAreClear": true
                  },
                  "testCoverage": {
                    "coversHappyPath": true,
                    "coversEdgeCases": false,
                    "coversNegativeScenarios": true
                  }
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(
                testCase.getId(),
                testCase.getTitle(),
                testCase.getType(),
                testCase.getPriority(),
                testCase.getStatus(),
                safeStr(testCase.getDescription()),
                safeStr(testCase.getPreconditions()),
                formatSteps(testCase.getStepsJson()),
                safeStr(testCase.getExpectedResult())
        );
    }

    // ==================== Clustering Prompt ====================

    /**
     * Строит промпт для кластеризации тест-кейсов.
     *
     * @param testCasesSummary сводка тест-кейсов
     * @return сформированный промпт
     */
    public String buildClusteringPrompt(String testCasesSummary) {
        return """
                Ты - эксперт по тестированию ПО. Твоя задача - сгруппировать тест-кейсы по семантической схожести.
                
                ## Тест-кейсы:
                %s
                
                ## Задача:
                Сгруппируй тест-кейсы в кластеры по функциональным областям и типам тестирования.
                Верни JSON:
                ```json
                {
                  "clusters": [
                    {
                      "name": "Название кластера",
                      "description": "Описание кластера",
                      "testCaseIds": ["id1", "id2"],
                      "commonTheme": "Общая тема",
                      "testTypes": ["POSITIVE", "NEGATIVE"],
                      "priority": "HIGH|MEDIUM|LOW"
                    }
                  ],
                  "clusterCount": 5,
                  "outliers": ["id1"],
                  "avgClusterSize": 10,
                  "recommendations": ["Рекомендации по оптимизации"]
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(testCasesSummary);
    }

    // ==================== Coverage Analysis Prompt ====================

    /**
     * Строит промпт для анализа покрытия тестами.
     *
     * @param projectName      название проекта
     * @param statistics       статистика
     * @param testCasesSummary сводка тест-кейсов
     * @return сформированный промпт
     */
    public String buildCoverageAnalysisPrompt(
            String projectName,
            Map<String, Object> statistics,
            String testCasesSummary) {

        return """
                Ты - эксперт по тестированию ПО. Твоя задача - проанализировать покрытие тестами.
                
                ## Проект: %s
                ## Статистика:
                - Всего тест-кейсов: %d
                - Позитивных: %d
                - Негативных: %d
                - Граничных: %d
                - Security: %d
                - Performance: %d
                - Автоматизированных: %d
                - Высокого приоритета: %d
                
                ## Примеры тест-кейсов:
                %s
                
                ## Задача:
                Проанализируй покрытие и верни JSON:
                ```json
                {
                  "overallCoverage": 75,
                  "coverageByType": {
                    "positive": 90,
                    "negative": 60,
                    "edgeCase": 40,
                    "security": 30
                  },
                  "gaps": [
                    {
                      "area": "Область",
                      "severity": "HIGH|MEDIUM|LOW",
                      "description": "Описание пробела",
                      "recommendation": "Рекомендация"
                    }
                  ],
                  "gapsCount": 5,
                  "recommendations": ["Рекомендации"],
                  "riskAreas": ["Зоны риска"]
                }
                ```
                
                Верни только JSON без дополнительного текста.
                """.formatted(
                projectName,
                statistics.getOrDefault("totalTestCases", 0),
                statistics.getOrDefault("positiveTests", 0),
                statistics.getOrDefault("negativeTests", 0),
                statistics.getOrDefault("edgeCaseTests", 0),
                statistics.getOrDefault("securityTests", 0),
                statistics.getOrDefault("performanceTests", 0),
                statistics.getOrDefault("automatedTests", 0),
                statistics.getOrDefault("highPriorityTests", 0),
                testCasesSummary
        );
    }

    // ==================== Template-based Prompts ====================

    /**
     * Рендерит промпт из шаблона.
     *
     * @param templateName имя шаблона
     * @param params       параметры
     * @return сформированный промпт
     */
    public Mono<String> renderTemplate(String templateName, Map<String, Object> params) {
        return promptService.renderAsync(templateName, params);
    }

    // ==================== Helper Methods ====================

    /**
     * Добавляет JSON формат к промпту.
     */
    private void appendJsonFormat(StringBuilder prompt, String jsonFormat) {
        prompt.append("\n## Ответ\n");
        prompt.append("Ответ в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append(jsonFormat);
        prompt.append("\n```\n\n");
        prompt.append("Верни только JSON без дополнительного текста.");
    }

    /**
     * Безопасное преобразование в строку.
     */
    public String safeStr(Object value) {
        if (value == null) return "Не указано";
        String str = value.toString();
        return str.isBlank() ? "Не указано" : str;
    }

    /**
     * Форматирование ключа статистики.
     */
    private String formatStatKey(String key) {
        // Преобразуем camelCase в читаемый формат
        return key.replaceAll("([a-z])([A-Z])", "$1 $2");
    }

    /**
     * Форматирование шагов тест-кейса.
     */
    private String formatSteps(Json steps) {
        if (steps == null) {
            return "Не указаны";
        }
        String stepsStr = steps.asString();
        if (stepsStr == null || stepsStr.isBlank()) {
            return "Не указаны";
        }
        return stepsStr;
    }

    /**
     * Строит промпт с JSON-форматом ответа.
     *
     * @param context    контекст
     * @param task       задача
     * @param jsonFormat формат JSON
     * @return промпт
     */
    public String buildPromptWithJsonFormat(String context, String task, String jsonFormat) {
        StringBuilder prompt = new StringBuilder();
        prompt.append(context).append("\n\n");
        prompt.append("## Задача\n");
        prompt.append(task).append("\n\n");
        appendJsonFormat(prompt, jsonFormat);
        return prompt.toString();
    }
}