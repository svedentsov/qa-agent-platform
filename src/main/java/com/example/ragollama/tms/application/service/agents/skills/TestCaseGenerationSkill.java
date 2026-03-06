package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.model.TestCaseGenerationResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для генерации тест-кейсов на основе требований.
 * <p>
 * Комбинирует:
 * - LLM для генерации тест-кейсов
 * - JsonExtractorUtil для парсинга ответов
 * <p>
 * Поддерживает генерацию различных типов тестов:
 * - POSITIVE - позитивные сценарии
 * - NEGATIVE - негативные сценарии
 * - EDGE_CASE - граничные случаи
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseGenerationSkill implements AgentSkill<TestCaseGenerationSkill.Context, TestCaseGenerationSkill.Result> {

    public static final String NAME = "test-case-generation";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Генерирует тест-кейсы на основе требований";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return generateTestCases(context);
    }

    /**
     * Генерирует тест-кейсы через LLM.
     */
    private Mono<Result> generateTestCases(Context context) {
        String prompt = buildGenerationPrompt(context);

        return llmClient.callForJson(prompt, ModelCapability.BALANCED)
                .map(response -> parseGeneratedTestCases(response, context))
                .map(this::buildResult)
                .onErrorResume(e -> {
                    log.warn("Test case generation failed", e);
                    return Mono.just(Result.error("Generation failed: " + e.getMessage()));
                });
    }

    /**
     * Строит промпт для генерации.
     */
    private String buildGenerationPrompt(Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - сгенерировать тест-кейсы на основе требований.\n\n");

        prompt.append("## Требования:\n");
        prompt.append(context.requirements()).append("\n\n");

        if (context.additionalContext() != null && !context.additionalContext().isEmpty()) {
            prompt.append("## Дополнительный контекст:\n");
            prompt.append(context.additionalContext()).append("\n\n");
        }

        prompt.append("## Параметры генерации:\n");
        prompt.append("- Количество тест-кейсов: ").append(context.count()).append("\n");
        prompt.append("- Типы тестов: ").append(String.join(", ", context.testTypes())).append("\n\n");

        prompt.append("## Задача:\n");
        prompt.append("Сгенерируй тест-кейсы в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("[\n");
        prompt.append("  {\n");
        prompt.append("    \"title\": \"Название тест-кейса\",\n");
        prompt.append("    \"type\": \"POSITIVE|NEGATIVE|EDGE_CASE\",\n");
        prompt.append("    \"priority\": \"CRITICAL|HIGH|MEDIUM|LOW\",\n");
        prompt.append("    \"description\": \"Описание тест-кейса\",\n");
        prompt.append("    \"preconditions\": \"Предусловия\",\n");
        prompt.append("    \"steps\": [\n");
        prompt.append("      {\"step\": 1, \"action\": \"Действие\", \"expected\": \"Ожидаемый результат\"}\n");
        prompt.append("    ],\n");
        prompt.append("    \"expectedResult\": \"Общий ожидаемый результат\",\n");
        prompt.append("    \"tags\": [\"тег1\", \"тег2\"]\n");
        prompt.append("  }\n");
        prompt.append("]\n");
        prompt.append("```\n\n");

        prompt.append("Требования к тест-кейсам:\n");
        prompt.append("1. Каждый тест-кейс должен быть атомарным и проверять одну конкретную функцию\n");
        prompt.append("2. Шаги должны быть чёткими и воспроизводимыми\n");
        prompt.append("3. Ожидаемые результаты должны быть проверяемыми\n");
        prompt.append("4. Покрой разные сценарии: позитивные, негативные, граничные случаи\n\n");

        prompt.append("Верни только JSON массив без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит сгенерированные тест-кейсы.
     */
    private List<TestCaseGenerationResult> parseGeneratedTestCases(String response, Context context) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return Collections.emptyList();
            }

            List<TestCaseGenerationResult> testCases = objectMapper.readValue(
                    cleanedJson,
                    new TypeReference<>() {
                    }
            );

            // Если есть projectId в контексте, пересоздаём тест-кейсы с projectId
            if (context.projectId() != null) {
                testCases = testCases.stream()
                        .map(tc -> TestCaseGenerationResult.full(
                                tc.title(),
                                tc.type(),
                                tc.priority(),
                                tc.description(),
                                tc.preconditions(),
                                tc.steps(),
                                tc.expectedResult(),
                                tc.tags(),
                                context.projectId()
                        ))
                        .toList();
            }

            return testCases;
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM: {}", response, e);
            return Collections.emptyList();
        }
    }

    /**
     * Строит финальный результат.
     */
    private Result buildResult(List<TestCaseGenerationResult> testCases) {
        // Подсчет по типам
        long positiveCount = testCases.stream()
                .filter(tc -> "POSITIVE".equalsIgnoreCase(tc.type()))
                .count();
        long negativeCount = testCases.stream()
                .filter(tc -> "NEGATIVE".equalsIgnoreCase(tc.type()))
                .count();
        long edgeCaseCount = testCases.stream()
                .filter(tc -> "EDGE_CASE".equalsIgnoreCase(tc.type()))
                .count();

        // Подсчет по приоритетам
        long criticalCount = testCases.stream()
                .filter(tc -> "CRITICAL".equalsIgnoreCase(tc.priority()))
                .count();
        long highCount = testCases.stream()
                .filter(tc -> "HIGH".equalsIgnoreCase(tc.priority()))
                .count();

        return new Result(
                true,
                null,
                testCases,
                testCases.size(),
                positiveCount,
                negativeCount,
                edgeCaseCount,
                criticalCount,
                highCount,
                generateSummary(testCases.size(), positiveCount, negativeCount, edgeCaseCount)
        );
    }

    /**
     * Генерирует сводку по результатам.
     */
    private String generateSummary(int total, long positive, long negative, long edgeCase) {
        return String.format(
                "Создано %d тест-кейсов: %d positive, %d negative, %d edge case",
                total, positive, negative, edgeCase
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст генерации тест-кейсов.
     */
    public record Context(
            String requirements,
            List<String> testTypes,
            int count,
            String additionalContext,
            UUID projectId
    ) {
        /**
         * Создаёт контекст с требованиями.
         */
        public static Context fromRequirements(String requirements) {
            return new Context(
                    requirements,
                    List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"),
                    5,
                    null,
                    null
            );
        }

        /**
         * Создаёт контекст с кастомными параметрами.
         */
        public static Context withParams(
                String requirements,
                List<String> testTypes,
                int count) {
            return new Context(requirements, testTypes, count, null, null);
        }

        /**
         * Создаёт полный контекст.
         */
        public static Context full(
                String requirements,
                List<String> testTypes,
                int count,
                String additionalContext,
                UUID projectId) {
            return new Context(requirements, testTypes, count, additionalContext, projectId);
        }

        /**
         * Добавляет дополнительный контекст.
         */
        public Context withAdditionalContext(String additionalContext) {
            return new Context(requirements, testTypes, count, additionalContext, projectId);
        }

        /**
         * Устанавливает проект.
         */
        public Context withProject(UUID projectId) {
            return new Context(requirements, testTypes, count, additionalContext, projectId);
        }
    }

    /**
     * Результат генерации тест-кейсов.
     */
    public record Result(
            boolean success,
            String error,
            List<TestCaseGenerationResult> testCases,
            int totalCount,
            long positiveCount,
            long negativeCount,
            long edgeCaseCount,
            long criticalPriorityCount,
            long highPriorityCount,
            String summary
    ) {
        /**
         * Создаёт результат с ошибкой.
         */
        public static Result error(String error) {
            return new Result(
                    false, error,
                    List.of(), 0, 0, 0, 0, 0, 0,
                    "Ошибка генерации: " + error
            );
        }

        /**
         * Проверяет, есть ли сгенерированные тест-кейсы.
         */
        public boolean hasTestCases() {
            return testCases != null && !testCases.isEmpty();
        }

        /**
         * Возвращает процент позитивных тестов.
         */
        public double positivePercentage() {
            return totalCount > 0 ? (double) positiveCount / totalCount * 100 : 0;
        }

        /**
         * Возвращает процент негативных тестов.
         */
        public double negativePercentage() {
            return totalCount > 0 ? (double) negativeCount / totalCount * 100 : 0;
        }
    }
}