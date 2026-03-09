package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.dto.agent.results.AgentResults.SimilarityResult;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.application.service.agents.tools.TextSimilarityTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для поиска похожих тест-кейсов.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейсов
 * - TextSimilarityTool для расчёта схожести
 * - LLM для семантического анализа (опционально)
 */
@Slf4j
@Component
public class SimilarityDetectionSkill extends AbstractSkill<SimilarityDetectionSkill.Context, SimilarityDetectionSkill.Result> {

    public static final String NAME = "similarity-detection";

    public SimilarityDetectionSkill(UnifiedLlmClient llmClient, ObjectMapper objectMapper, JsonExtractorUtil jsonExtractorUtil) {
        super(llmClient, objectMapper, jsonExtractorUtil);
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Находит похожие и дублирующиеся тест-кейсы";
    }

    @Override
    protected Result createErrorResult(String message) {
        return Result.error(message);
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(
                TextSimilarityTool.NAME,
                TestCaseLoaderTool.NAME
        );
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        // Проверяем наличие необходимых инструментов
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        // Получаем инструменты
        TextSimilarityTool similarityTool = (TextSimilarityTool) tools.get(TextSimilarityTool.NAME);
        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);

        // Загружаем исходный тест-кейс
        return loaderTool.execute(TestCaseLoaderTool.Input.single(context.testCaseId()))
                .flatMap(sourceOutput -> {
                    if (!sourceOutput.success()) {
                        return Mono.just(Result.error(sourceOutput.error()));
                    }

                    TestCase sourceTestCase = sourceOutput.testCase();

                    // Загружаем кандидатов для сравнения
                    return loadCandidates(loaderTool, context, sourceTestCase)
                            .flatMap(candidates -> analyzeSimilarities(
                                    sourceTestCase,
                                    candidates,
                                    similarityTool,
                                    context
                            ));
                });
    }

    /**
     * Загружает кандидатов для сравнения.
     */
    private Mono<List<TestCase>> loadCandidates(
            TestCaseLoaderTool loaderTool,
            Context context,
            TestCase sourceTestCase) {

        TestCaseLoaderTool.Input input;
        if (context.projectId() != null) {
            input = TestCaseLoaderTool.Input.byProjectExcluding(context.projectId(), sourceTestCase.getId());
        } else {
            input = TestCaseLoaderTool.Input.all(context.maxCandidates());
        }

        return loaderTool.execute(input)
                .map(output -> output.hasTestCases() ? output.testCases() : List.<TestCase>of());
    }

    /**
     * Анализирует схожесть исходного тест-кейса с кандидатами.
     */
    private Mono<Result> analyzeSimilarities(
            TestCase source,
            List<TestCase> candidates,
            TextSimilarityTool similarityTool,
            Context context) {

        List<SimilarityResult> results = new ArrayList<>();
        TextSimilarityTool.Thresholds thresholds = TextSimilarityTool.Thresholds.defaultThresholds();

        // Если заданы кастомные пороги
        if (context.highThreshold() > 0) {
            thresholds = new TextSimilarityTool.Thresholds(
                    context.highThreshold(),
                    context.mediumThreshold(),
                    context.lowThreshold()
            );
        }

        for (TestCase candidate : candidates) {
            // Рассчитываем схожесть по разным аспектам
            TextSimilarityTool.Output titleSimilarity = similarityTool.execute(
                    TextSimilarityTool.Input.of(
                            source.getTitle(),
                            candidate.getTitle(),
                            TextSimilarityTool.Algorithm.HYBRID
                    )).block();

            TextSimilarityTool.Output descSimilarity = similarityTool.execute(
                    TextSimilarityTool.Input.of(
                            safeStr(source.getDescription()),
                            safeStr(candidate.getDescription()),
                            TextSimilarityTool.Algorithm.HYBRID
                    )).block();

            TextSimilarityTool.Output stepsSimilarity = calculateStepsSimilarity(
                    similarityTool, source, candidate);

            // Взвешенная общая схожесть
            double overallSimilarity = calculateOverallSimilarity(
                    titleSimilarity != null ? titleSimilarity.similarity() : 0,
                    descSimilarity != null ? descSimilarity.similarity() : 0,
                    stepsSimilarity != null ? stepsSimilarity.similarity() : 0
            );

            // Фильтруем по минимальному порогу
            if (overallSimilarity >= context.minSimilarity()) {
                SimilarityResult result = new SimilarityResult();
                result.setTestCaseId(candidate.getId());
                result.setTestCaseTitle(candidate.getTitle());
                result.setOverallSimilarity(overallSimilarity);
                result.setTitleSimilarity(titleSimilarity != null ? titleSimilarity.similarity() : 0);
                result.setDescriptionSimilarity(descSimilarity != null ? descSimilarity.similarity() : 0);
                result.setStepsSimilarity(stepsSimilarity != null ? stepsSimilarity.similarity() : 0);
                result.setSimilarityLevel(similarityTool.determineSimilarityLevel(overallSimilarity, thresholds).name());
                result.setMatchReasons(determineMatchReasons(
                        titleSimilarity != null ? titleSimilarity.similarity() : 0,
                        descSimilarity != null ? descSimilarity.similarity() : 0,
                        stepsSimilarity != null ? stepsSimilarity.similarity() : 0
                ));
                results.add(result);
            }
        }

        // Сортируем по убыванию схожести
        results.sort((a, b) -> Double.compare(b.getOverallSimilarity(), a.getOverallSimilarity()));

        // Ограничиваем количество результатов
        List<SimilarityResult> topResults = results.stream()
                .limit(context.maxResults())
                .collect(Collectors.toList());

        // Опционально: AI-анализ для топ результатов
        if (context.useAiAnalysis() && !topResults.isEmpty()) {
            return enhanceWithAIAnalysis(source, topResults)
                    .map(enhanced -> buildResult(enhanced, results.size()));
        }

        return Mono.just(buildResult(topResults, results.size()));
    }

    /**
     * Рассчитывает схожесть шагов.
     */
    private TextSimilarityTool.Output calculateStepsSimilarity(
            TextSimilarityTool similarityTool,
            TestCase source,
            TestCase candidate) {

        String sourceSteps = source.getStepsJson() != null ? source.getStepsJson().asString() : null;
        String candidateSteps = candidate.getStepsJson() != null ? candidate.getStepsJson().asString() : null;

        if (sourceSteps == null || candidateSteps == null) {
            return TextSimilarityTool.Output.empty();
        }

        return similarityTool.execute(
                TextSimilarityTool.Input.of(sourceSteps, candidateSteps)
        ).block();
    }

    /**
     * Рассчитывает общую схожесть с весами.
     */
    private double calculateOverallSimilarity(double title, double desc, double steps) {
        return title * 0.4 + desc * 0.3 + steps * 0.3;
    }

    /**
     * Определяет причины совпадения.
     */
    private List<String> determineMatchReasons(double titleSim, double descSim, double stepsSim) {
        List<String> reasons = new ArrayList<>();
        if (titleSim >= 0.7) reasons.add("Похожие названия");
        if (descSim >= 0.7) reasons.add("Похожие описания");
        if (stepsSim >= 0.7) reasons.add("Похожие шаги");
        return reasons;
    }

    /**
     * Улучшает результаты с помощью AI-анализа.
     */
    private Mono<List<SimilarityResult>> enhanceWithAIAnalysis(
            TestCase source,
            List<SimilarityResult> results) {

        if (results.isEmpty()) {
            return Mono.just(results);
        }

        String prompt = buildAIPrompt(source, results);

        return llmClient.call(prompt)
                .map(response -> applyAIEnhancement(results, response))
                .onErrorResume(e -> {
                    log.warn("AI enhancement failed, using basic results", e);
                    return Mono.just(results);
                });
    }

    /**
     * Строит промпт для AI-анализа.
     */
    private String buildAIPrompt(TestCase source, List<SimilarityResult> results) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Проанализируй сходство тест-кейса с другими тест-кейсами:\n\n");
        prompt.append("## Исходный тест-кейс\n");
        prompt.append("**Название:** ").append(source.getTitle()).append("\n");
        prompt.append("**Описание:** ").append(safeStr(source.getDescription())).append("\n\n");

        prompt.append("## Кандидаты на сходство\n");
        for (int i = 0; i < Math.min(5, results.size()); i++) {
            SimilarityResult r = results.get(i);
            prompt.append(i + 1).append(". **").append(r.getTestCaseTitle())
                    .append("** (сходство: ").append(String.format("%.0f%%", r.getOverallSimilarity() * 100))
                    .append(")\n");
        }

        prompt.append("\n## Задача\n");
        prompt.append("Для каждого кандидата укажи, является ли он:\n");
        prompt.append("- DUPLICATE - точный дубликат\n");
        prompt.append("- SIMILAR - семантически похожий\n");
        prompt.append("- RELATED - связанный по функциональности\n");
        prompt.append("- DIFFERENT - разные тест-кейсы\n\n");

        prompt.append("Ответ в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("[\n");
        prompt.append("  {\"index\": 1, \"relation\": \"DUPLICATE|SIMILAR|RELATED|DIFFERENT\", \"reason\": \"причина\"}\n");
        prompt.append("]\n");
        prompt.append("```\n");

        return prompt.toString();
    }

    /**
     * Применяет AI-улучшения к результатам.
     */
    @SuppressWarnings("unchecked")
    private List<SimilarityResult> applyAIEnhancement(List<SimilarityResult> results, String aiResponse) {
        try {
            // Простой парсинг JSON ответа
            String json = aiResponse;
            if (json.contains("```json")) {
                json = json.substring(json.indexOf("```json") + 7, json.lastIndexOf("```"));
            } else if (json.contains("```")) {
                json = json.substring(json.indexOf("```") + 3, json.lastIndexOf("```"));
            }

            // Парсим массив результатов
            // Здесь используется упрощённый парсинг, в реальности лучше использовать ObjectMapper
            for (int i = 0; i < results.size() && i < 5; i++) {
                int index = json.indexOf("\"index\": " + (i + 1));
                if (index > 0) {
                    int relationStart = json.indexOf("\"relation\":", index);
                    if (relationStart > 0) {
                        int valueStart = json.indexOf("\"", relationStart + 12) + 1;
                        int valueEnd = json.indexOf("\"", valueStart);
                        if (valueStart > 0 && valueEnd > valueStart) {
                            String relation = json.substring(valueStart, valueEnd);
                            results.get(i).setAiRelation(relation);
                        }
                    }
                }
            }
        } catch (Exception e) {
            log.warn("Failed to parse AI enhancement", e);
        }

        return results;
    }

    /**
     * Строит финальный результат.
     */
    private Result buildResult(List<SimilarityResult> similarCases, int totalAnalyzed) {
        return new Result(
                true,
                null,
                similarCases,
                totalAnalyzed,
                similarCases.stream().filter(r -> "HIGH".equals(r.getSimilarityLevel())).count(),
                similarCases.stream().filter(r -> "DUPLICATE".equals(r.getAiRelation())).count(),
                generateRecommendations(similarCases)
        );
    }

    /**
     * Генерирует рекомендации.
     */
    private List<String> generateRecommendations(List<SimilarityResult> results) {
        List<String> recommendations = new ArrayList<>();
        if (results.stream().anyMatch(r -> "DUPLICATE".equals(r.getAiRelation()))) {
            recommendations.add("Обнаружены потенциальные дубликаты. Рассмотрите объединение или удаление.");
        }
        if (results.stream().filter(r -> "HIGH".equals(r.getSimilarityLevel())).count() > 2) {
            recommendations.add("Много похожих тест-кейсов. Проверьте необходимость всех.");
        }
        return recommendations;
    }

    // ==================== Context & Result ====================

    /**
     * Контекст выполнения навыка.
     */
    public record Context(
            UUID testCaseId,
            UUID projectId,
            double minSimilarity,
            int maxResults,
            int maxCandidates,
            boolean useAiAnalysis,
            double highThreshold,
            double mediumThreshold,
            double lowThreshold
    ) {
        public static Context forTestCase(UUID testCaseId) {
            return new Context(testCaseId, null, 0.45, 10, 100, false, 0, 0, 0);
        }

        public static Context forTestCaseInProject(UUID testCaseId, UUID projectId) {
            return new Context(testCaseId, projectId, 0.45, 10, 100, false, 0, 0, 0);
        }

        public static Context withAi(UUID testCaseId, UUID projectId) {
            return new Context(testCaseId, projectId, 0.45, 10, 100, true, 0, 0, 0);
        }

        public Context withMinSimilarity(double minSimilarity) {
            return new Context(testCaseId, projectId, minSimilarity, maxResults, maxCandidates,
                    useAiAnalysis, highThreshold, mediumThreshold, lowThreshold);
        }

        public Context withMaxResults(int maxResults) {
            return new Context(testCaseId, projectId, minSimilarity, maxResults, maxCandidates,
                    useAiAnalysis, highThreshold, mediumThreshold, lowThreshold);
        }

        public Context withAiAnalysis(boolean useAiAnalysis) {
            return new Context(testCaseId, projectId, minSimilarity, maxResults, maxCandidates,
                    useAiAnalysis, highThreshold, mediumThreshold, lowThreshold);
        }
    }

    /**
     * Результат выполнения навыка.
     */
    public record Result(
            boolean success,
            String error,
            List<SimilarityResult> similarCases,
            int totalAnalyzed,
            long highSimilarityCount,
            long potentialDuplicates,
            List<String> recommendations
    ) {
        public static Result error(String error) {
            return new Result(false, error, List.of(), 0, 0, 0, List.of());
        }

        public static Result empty() {
            return new Result(true, null, List.of(), 0, 0, 0, List.of());
        }

        public boolean hasSimilarCases() {
            return similarCases != null && !similarCases.isEmpty();
        }

        public boolean hasDuplicates() {
            return potentialDuplicates > 0;
        }
    }
}