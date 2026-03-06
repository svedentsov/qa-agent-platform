package com.example.ragollama.tms.application.service.agents.tools;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Tool для расчёта схожести текстов.
 * Предоставляет различные алгоритмы сравнения текстовых строк.
 * <p>
 * Используется в:
 * - TestCaseSimilarityAgent
 * - TestCaseBulkOperationsAgent
 * - TestCaseDeduplicatorAgent
 */
@Slf4j
@Component
public class TextSimilarityTool implements AgentTool<TextSimilarityTool.Input, TextSimilarityTool.Output> {

    public static final String NAME = "text-similarity";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Вычисляет схожесть между двумя текстами используя различные алгоритмы (Levenshtein, Jaccard, Cosine, Hybrid)";
    }

    @Override
    public Mono<Output> execute(Input input) {
        return Mono.fromSupplier(() -> calculateSimilarity(input));
    }

    /**
     * Основной метод расчёта схожести.
     */
    private Output calculateSimilarity(Input input) {
        String text1 = normalize(input.text1());
        String text2 = normalize(input.text2());

        if (text1.isEmpty() || text2.isEmpty()) {
            return Output.empty();
        }

        if (text1.equals(text2)) {
            return Output.identical();
        }

        double similarity = switch (input.algorithm()) {
            case LEVENSHTEIN -> levenshteinSimilarity(text1, text2);
            case JACCARD -> jaccardSimilarity(text1, text2);
            case COSINE -> cosineSimilarity(text1, text2);
            case HYBRID -> hybridSimilarity(text1, text2, input.weights());
        };

        return new Output(
                similarity,
                input.algorithm().name(),
                determineSimilarityLevel(similarity, input.thresholds())
        );
    }

    // ==================== Алгоритмы схожести ====================

    /**
     * Схожесть на основе расстояния Левенштейна.
     * Хорошо подходит для опечаток и небольших изменений.
     */
    public double levenshteinSimilarity(String s1, String s2) {
        int distance = levenshteinDistance(s1, s2);
        int maxLength = Math.max(s1.length(), s2.length());
        return maxLength == 0 ? 1.0 : 1.0 - (double) distance / maxLength;
    }

    /**
     * Расстояние Левенштейна (количество операций для превращения одной строки в другую).
     */
    public int levenshteinDistance(String s1, String s2) {
        int[][] dp = new int[s1.length() + 1][s2.length() + 1];

        for (int i = 0; i <= s1.length(); i++) dp[i][0] = i;
        for (int j = 0; j <= s2.length(); j++) dp[0][j] = j;

        for (int i = 1; i <= s1.length(); i++) {
            for (int j = 1; j <= s2.length(); j++) {
                int cost = s1.charAt(i - 1) == s2.charAt(j - 1) ? 0 : 1;
                dp[i][j] = Math.min(
                        Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1),
                        dp[i - 1][j - 1] + cost
                );
            }
        }

        return dp[s1.length()][s2.length()];
    }

    /**
     * Схожесть Жаккара (отношение пересечения к объединению множеств слов).
     * Хорошо подходит для сравнения смысла текстов.
     */
    public double jaccardSimilarity(String s1, String s2) {
        Set<String> words1 = tokenize(s1);
        Set<String> words2 = tokenize(s2);

        if (words1.isEmpty() && words2.isEmpty()) return 1.0;
        if (words1.isEmpty() || words2.isEmpty()) return 0.0;

        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);

        Set<String> union = new HashSet<>(words1);
        union.addAll(words2);

        return (double) intersection.size() / union.size();
    }

    /**
     * Косинусная схожесть (угол между векторами слов).
     * Хорошо работает для текстов разной длины.
     */
    public double cosineSimilarity(String s1, String s2) {
        Map<String, Integer> freq1 = getWordFrequencies(s1);
        Map<String, Integer> freq2 = getWordFrequencies(s2);

        Set<String> allWords = new HashSet<>();
        allWords.addAll(freq1.keySet());
        allWords.addAll(freq2.keySet());

        if (allWords.isEmpty()) return 1.0;

        double dotProduct = 0.0;
        double norm1 = 0.0;
        double norm2 = 0.0;

        for (String word : allWords) {
            int f1 = freq1.getOrDefault(word, 0);
            int f2 = freq2.getOrDefault(word, 0);
            dotProduct += f1 * f2;
            norm1 += f1 * f1;
            norm2 += f2 * f2;
        }

        if (norm1 == 0 || norm2 == 0) return 0.0;

        return dotProduct / (Math.sqrt(norm1) * Math.sqrt(norm2));
    }

    /**
     * Гибридная схожесть - комбинация нескольких алгоритмов.
     * Позволяет учитывать разные аспекты схожести.
     */
    public double hybridSimilarity(String s1, String s2, Weights weights) {
        double levenshtein = levenshteinSimilarity(s1, s2);
        double jaccard = jaccardSimilarity(s1, s2);
        double cosine = cosineSimilarity(s1, s2);

        return levenshtein * weights.levenshtein()
                + jaccard * weights.jaccard()
                + cosine * weights.cosine();
    }

    // ==================== Вспомогательные методы ====================

    /**
     * Нормализация текста.
     */
    public String normalize(String text) {
        if (text == null) return "";
        return text.toLowerCase()
                .replaceAll("[^a-zа-я0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    /**
     * Токенизация текста в множество слов.
     */
    public Set<String> tokenize(String text) {
        if (text == null || text.isBlank()) return Set.of();

        return Arrays.stream(text.split("\\s+"))
                .filter(word -> word.length() > 2) // Игнорируем короткие слова
                .collect(Collectors.toSet());
    }

    /**
     * Получение частот слов.
     */
    public Map<String, Integer> getWordFrequencies(String text) {
        if (text == null || text.isBlank()) return Map.of();

        Map<String, Integer> frequencies = new HashMap<>();
        String[] words = text.split("\\s+");

        for (String word : words) {
            if (word.length() > 2) {
                frequencies.merge(word, 1, Integer::sum);
            }
        }

        return frequencies;
    }

    /**
     * Определение уровня схожести.
     */
    public SimilarityLevel determineSimilarityLevel(double similarity, Thresholds thresholds) {
        if (similarity >= thresholds.high()) {
            return SimilarityLevel.HIGH;
        } else if (similarity >= thresholds.medium()) {
            return SimilarityLevel.MEDIUM;
        } else if (similarity >= thresholds.low()) {
            return SimilarityLevel.LOW;
        } else {
            return SimilarityLevel.NONE;
        }
    }

    // ==================== Input/Output Records ====================

    /**
     * Входные данные для расчёта схожести.
     */
    public record Input(
            String text1,
            String text2,
            Algorithm algorithm,
            Weights weights,
            Thresholds thresholds
    ) {
        public static Input of(String text1, String text2) {
            return new Input(text1, text2, Algorithm.HYBRID, Weights.defaultWeights(), Thresholds.defaultThresholds());
        }

        public static Input of(String text1, String text2, Algorithm algorithm) {
            return new Input(text1, text2, algorithm, Weights.defaultWeights(), Thresholds.defaultThresholds());
        }

        public static Input withThresholds(String text1, String text2, Thresholds thresholds) {
            return new Input(text1, text2, Algorithm.HYBRID, Weights.defaultWeights(), thresholds);
        }
    }

    /**
     * Результат расчёта схожести.
     */
    public record Output(
            double similarity,
            String algorithm,
            SimilarityLevel level
    ) {
        public static Output empty() {
            return new Output(0.0, "NONE", SimilarityLevel.NONE);
        }

        public static Output identical() {
            return new Output(1.0, "IDENTICAL", SimilarityLevel.HIGH);
        }

        public boolean isAboveThreshold(double threshold) {
            return similarity >= threshold;
        }

        public boolean isHigh() {
            return level == SimilarityLevel.HIGH;
        }

        public boolean isAtLeastMedium() {
            return level == SimilarityLevel.HIGH || level == SimilarityLevel.MEDIUM;
        }
    }

    /**
     * Алгоритмы расчёта схожести.
     */
    public enum Algorithm {
        LEVENSHTEIN,  // Посимвольное сравнение
        JACCARD,      // Множество слов
        COSINE,       // Векторное представление
        HYBRID        // Комбинация алгоритмов
    }

    /**
     * Уровни схожести.
     */
    public enum SimilarityLevel {
        HIGH(0.85),    // Потенциальный дубликат
        MEDIUM(0.65),  // Похожий тест-кейс
        LOW(0.45),     // Связанный по функциональности
        NONE(0.0);     // Разные тест-кейсы

        private final double threshold;

        SimilarityLevel(double threshold) {
            this.threshold = threshold;
        }

        public double getThreshold() {
            return threshold;
        }
    }

    /**
     * Веса для гибридного алгоритма.
     */
    public record Weights(double levenshtein, double jaccard, double cosine) {
        public static Weights defaultWeights() {
            return new Weights(0.3, 0.4, 0.3);
        }

        public static Weights forTitles() {
            // Для названий важнее посимвольное сравнение
            return new Weights(0.5, 0.3, 0.2);
        }

        public static Weights forDescriptions() {
            // Для описаний важнее смысл
            return new Weights(0.2, 0.4, 0.4);
        }

        public static Weights forSteps() {
            // Для шагов важнее последовательность
            return new Weights(0.4, 0.3, 0.3);
        }
    }

    /**
     * Пороги для определения уровня схожести.
     */
    public record Thresholds(double high, double medium, double low) {
        public static Thresholds defaultThresholds() {
            return new Thresholds(0.85, 0.65, 0.45);
        }

        public static Thresholds strict() {
            return new Thresholds(0.95, 0.80, 0.60);
        }

        public static Thresholds lenient() {
            return new Thresholds(0.75, 0.55, 0.35);
        }
    }

    /**
     * Уровень схожести (alias для SimilarityLevel для обратной совместимости).
     */
    public static SimilarityLevel Level = null; // Type alias через импорт

    /**
     * Запись о результате сравнения двух текстов.
     */
    public record SimilarityScore(
            String text1,
            String text2,
            double similarity,
            String algorithm,
            SimilarityLevel level
    ) {
        public boolean isHigh() {
            return level == SimilarityLevel.HIGH;
        }

        public boolean isAtLeastMedium() {
            return level == SimilarityLevel.HIGH || level == SimilarityLevel.MEDIUM;
        }

        public String getFormattedSimilarity() {
            return String.format("%.1f%%", similarity * 100);
        }
    }
}
