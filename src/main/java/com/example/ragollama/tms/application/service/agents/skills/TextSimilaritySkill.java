package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.TextSimilarityTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для расчёта схожести текстов.
 * <p>
 * Предоставляет простой интерфейс для сравнения текстов без необходимости
 * загрузки тест-кейсов из базы. Переиспользует TextSimilarityTool.
 * <p>
 * В отличие от SimilarityDetectionSkill и DeduplicationSkill, этот Skill:
 * - Работает напрямую с текстовыми строками
 * - Не требует загрузки тест-кейсов
 * - Поддерживает пакетное сравнение нескольких текстов
 * <p>
 * Используется в:
 * - TestCaseRecommendationAgent - для поиска похожих тест-кейсов по контенту
 * - SimilarityDetectionSkill - для детального анализа схожести
 * - DeduplicationSkill - для поиска дубликатов
 */
@Slf4j
@Component
public class TextSimilaritySkill implements AgentSkill<TextSimilaritySkill.Context, TextSimilaritySkill.Result> {

    public static final String NAME = "text-similarity-skill";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Вычисляет схожесть между текстами используя различные алгоритмы (Cosine, Jaccard, Levenshtein)";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(TextSimilarityTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        // Проверяем наличие необходимых инструментов
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        TextSimilarityTool similarityTool = (TextSimilarityTool) tools.get(TextSimilarityTool.NAME);

        return Mono.fromCallable(() -> calculateSimilarities(context, similarityTool));
    }

    /**
     * Вычисляет схожести согласно контексту.
     */
    private Result calculateSimilarities(Context context, TextSimilarityTool tool) {
        try {
            // Одиночное сравнение
            if (context.texts().size() == 2 && context.candidates().isEmpty()) {
                return calculateSingleComparison(context, tool);
            }

            // Пакетное сравнение
            return calculateBatchComparisons(context, tool);

        } catch (Exception e) {
            log.error("Error calculating similarities", e);
            return Result.error("Error calculating similarities: " + e.getMessage());
        }
    }

    /**
     * Вычисляет одиночное сравнение двух текстов.
     */
    private Result calculateSingleComparison(Context context, TextSimilarityTool tool) {
        String text1 = context.texts().get(0);
        String text2 = context.texts().get(1);

        TextSimilarityTool.Input input = buildInput(context, text1, text2);
        TextSimilarityTool.Output output = tool.execute(input).block();

        if (output == null) {
            return Result.error("Failed to calculate similarity");
        }

        SimilarityScore score = new SimilarityScore(
                text1,
                text2,
                output.similarity(),
                output.algorithm(),
                output.level().name()
        );

        return new Result(
                true,
                null,
                List.of(score),
                1,
                Map.of(),
                null
        );
    }

    /**
     * Вычисляет пакетные сравнения (один текст против списка кандидатов).
     */
    private Result calculateBatchComparisons(Context context, TextSimilarityTool tool) {
        List<SimilarityScore> scores = new ArrayList<>();
        String sourceText = context.texts().get(0);

        // Определяем кандидатов для сравнения
        List<String> candidates = context.candidates().isEmpty()
                ? context.texts().subList(1, context.texts().size())
                : context.candidates();

        for (String candidate : candidates) {
            TextSimilarityTool.Input input = buildInput(context, sourceText, candidate);
            TextSimilarityTool.Output output = tool.execute(input).block();

            if (output != null && output.similarity() >= context.minThreshold()) {
                SimilarityScore score = new SimilarityScore(
                        sourceText,
                        candidate,
                        output.similarity(),
                        output.algorithm(),
                        output.level().name()
                );
                scores.add(score);
            }
        }

        // Сортируем по убыванию схожести
        scores.sort((a, b) -> Double.compare(b.similarity(), a.similarity()));

        // Ограничиваем количество результатов
        List<SimilarityScore> topScores = scores.stream()
                .limit(context.maxResults())
                .collect(Collectors.toList());

        // Группировка по уровням схожести
        Map<String, List<SimilarityScore>> byLevel = scores.stream()
                .collect(Collectors.groupingBy(SimilarityScore::level));

        return new Result(
                true,
                null,
                topScores,
                candidates.size(),
                byLevel,
                generateInsights(topScores)
        );
    }

    /**
     * Строит Input для TextSimilarityTool.
     */
    private TextSimilarityTool.Input buildInput(Context context, String text1, String text2) {
        TextSimilarityTool.Algorithm algorithm = context.algorithm() != null
                ? context.algorithm()
                : TextSimilarityTool.Algorithm.HYBRID;

        TextSimilarityTool.Weights weights = context.weights() != null
                ? context.weights()
                : TextSimilarityTool.Weights.defaultWeights();

        TextSimilarityTool.Thresholds thresholds = context.thresholds() != null
                ? context.thresholds()
                : TextSimilarityTool.Thresholds.defaultThresholds();

        return new TextSimilarityTool.Input(text1, text2, algorithm, weights, thresholds);
    }

    /**
     * Генерирует инсайты на основе результатов.
     */
    private List<String> generateInsights(List<SimilarityScore> scores) {
        List<String> insights = new ArrayList<>();

        if (scores.isEmpty()) {
            insights.add("Схожие тексты не найдены");
            return insights;
        }

        // Анализ верхнего результата
        SimilarityScore topScore = scores.get(0);
        if (topScore.similarity() >= 0.95) {
            insights.add("Обнаружен почти идентичный текст (схожесть: " + formatPercent(topScore.similarity()) + ")");
        } else if (topScore.similarity() >= 0.85) {
            insights.add("Обнаружен очень похожий текст (схожесть: " + formatPercent(topScore.similarity()) + ")");
        } else if (topScore.similarity() >= 0.70) {
            insights.add("Обнаружен частично похожий текст (схожесть: " + formatPercent(topScore.similarity()) + ")");
        }

        // Статистика по уровням
        long highCount = scores.stream().filter(s -> "HIGH".equals(s.level())).count();
        long mediumCount = scores.stream().filter(s -> "MEDIUM".equals(s.level())).count();

        if (highCount > 0) {
            insights.add("Найдено " + highCount + " текстов с высокой схожестью");
        }
        if (mediumCount > 0) {
            insights.add("Найдено " + mediumCount + " текстов со средней схожестью");
        }

        return insights;
    }

    private String formatPercent(double value) {
        return String.format("%.0f%%", value * 100);
    }

    // ==================== Context & Result ====================

    /**
     * Контекст выполнения навыка.
     */
    public record Context(
            /** Список текстов для сравнения. Первый текст - источник. */
            List<String> texts,
            /** Список кандидатов для сравнения (опционально). */
            List<String> candidates,
            /** Алгоритм сравнения. */
            TextSimilarityTool.Algorithm algorithm,
            /** Веса для гибридного алгоритма. */
            TextSimilarityTool.Weights weights,
            /** Пороги для определения уровня схожести. */
            TextSimilarityTool.Thresholds thresholds,
            /** Минимальный порог схожести для включения в результат. */
            double minThreshold,
            /** Максимальное количество результатов. */
            int maxResults
    ) {
        /**
         * Создаёт контекст для сравнения двух текстов.
         */
        public static Context compare(String text1, String text2) {
            return new Context(
                    List.of(text1, text2),
                    List.of(),
                    TextSimilarityTool.Algorithm.HYBRID,
                    null, null,
                    0.0,
                    1
            );
        }

        /**
         * Создаёт контекст для поиска похожих текстов.
         */
        public static Context findSimilar(String sourceText, List<String> candidateTexts) {
            return new Context(
                    List.of(sourceText),
                    candidateTexts,
                    TextSimilarityTool.Algorithm.HYBRID,
                    null, null,
                    0.45,
                    10
            );
        }

        /**
         * Создаёт контекст для поиска дубликатов (высокий порог).
         */
        public static Context findDuplicates(String sourceText, List<String> candidateTexts) {
            return new Context(
                    List.of(sourceText),
                    candidateTexts,
                    TextSimilarityTool.Algorithm.HYBRID,
                    TextSimilarityTool.Weights.defaultWeights(),
                    TextSimilarityTool.Thresholds.strict(),
                    0.85,
                    20
            );
        }

        /**
         * Создаёт контекст с кастомным алгоритмом.
         */
        public static Context withAlgorithm(String sourceText, List<String> candidateTexts,
                                            TextSimilarityTool.Algorithm algorithm) {
            return new Context(
                    List.of(sourceText),
                    candidateTexts,
                    algorithm,
                    null, null,
                    0.45,
                    10
            );
        }

        /**
         * Создаёт контекст с кастомными весами.
         */
        public static Context withWeights(String sourceText, List<String> candidateTexts,
                                          TextSimilarityTool.Weights weights) {
            return new Context(
                    List.of(sourceText),
                    candidateTexts,
                    TextSimilarityTool.Algorithm.HYBRID,
                    weights, null,
                    0.45,
                    10
            );
        }

        public Context withMinThreshold(double minThreshold) {
            return new Context(texts, candidates, algorithm, weights, thresholds,
                    minThreshold, maxResults);
        }

        public Context withMaxResults(int maxResults) {
            return new Context(texts, candidates, algorithm, weights, thresholds,
                    minThreshold, maxResults);
        }
    }

    /**
     * Результат расчёта схожести.
     */
    public record Result(
            boolean success,
            String error,
            List<SimilarityScore> scores,
            int totalCompared,
            Map<String, List<SimilarityScore>> scoresByLevel,
            List<String> insights
    ) {
        public static Result error(String error) {
            return new Result(false, error, List.of(), 0, Map.of(), List.of());
        }

        public static Result empty() {
            return new Result(true, null, List.of(), 0, Map.of(), List.of("Нет текстов для сравнения"));
        }

        public boolean hasScores() {
            return scores != null && !scores.isEmpty();
        }

        public boolean hasHighSimilarity() {
            return scoresByLevel != null && scoresByLevel.containsKey("HIGH");
        }

        public List<SimilarityScore> highSimilarityScores() {
            return scoresByLevel != null ? scoresByLevel.getOrDefault("HIGH", List.of()) : List.of();
        }

        public List<SimilarityScore> mediumSimilarityScores() {
            return scoresByLevel != null ? scoresByLevel.getOrDefault("MEDIUM", List.of()) : List.of();
        }
    }

    /**
     * Оценка схожести двух текстов.
     */
    public record SimilarityScore(
            String sourceText,
            String candidateText,
            double similarity,
            String algorithm,
            String level
    ) {
        public boolean isHighSimilarity() {
            return similarity >= 0.85;
        }

        public boolean isMediumSimilarity() {
            return similarity >= 0.65 && similarity < 0.85;
        }

        public boolean isLowSimilarity() {
            return similarity >= 0.45 && similarity < 0.65;
        }

        public String similarityPercent() {
            return String.format("%.1f%%", similarity * 100);
        }
    }
}
