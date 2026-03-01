package com.example.ragollama.tms.application.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * DTO для результата AI-ревью тест-кейса (для API ответов).
 * Используется для передачи данных между слоями приложения.
 */
public record TestCaseReviewDto(
        UUID testCaseId,
        String testCaseTitle,
        int overallScore,
        Map<String, Integer> scores,
        List<String> issues,
        List<String> recommendations,
        List<String> strengths,
        String qualityLevel
) {
    /**
     * Оценки по критериям.
     */
    public record Scores(
            int completeness,
            int clarity,
            int correctness,
            int testData,
            int edgeCases
    ) {
        public Map<String, Integer> toMap() {
            return Map.of(
                    "completeness", completeness,
                    "clarity", clarity,
                    "correctness", correctness,
                    "testData", testData,
                    "edgeCases", edgeCases
            );
        }
    }

    /**
     * Возвращает уровень качества на основе оценки.
     */
    public static String getQualityLevel(int score) {
        if (score >= 9) return "EXCELLENT";
        if (score >= 7) return "GOOD";
        if (score >= 5) return "ACCEPTABLE";
        if (score >= 3) return "NEEDS_IMPROVEMENT";
        return "POOR";
    }

    /**
     * Создаёт результат с ошибкой.
     */
    public static TestCaseReviewDto error(UUID testCaseId, String testCaseTitle, String errorMessage) {
        return new TestCaseReviewDto(
                testCaseId,
                testCaseTitle,
                0,
                Map.of(),
                List.of(errorMessage),
                List.of("Попробуйте повторить анализ позже"),
                List.of(),
                "ERROR"
        );
    }

    /**
     * Создаёт результат по умолчанию.
     */
    public static TestCaseReviewDto defaultResult(UUID testCaseId, String testCaseTitle) {
        return new TestCaseReviewDto(
                testCaseId,
                testCaseTitle,
                5,
                new Scores(5, 5, 5, 5, 5).toMap(),
                List.of("Не удалось выполнить AI-анализ"),
                List.of("Попробуйте повторить анализ позже"),
                List.of(),
                "ACCEPTABLE"
        );
    }
}