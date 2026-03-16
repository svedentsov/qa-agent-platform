package com.example.ragollama.tms.application.dto.agent.results;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Агрегатор общих DTO для результатов работы AI-агентов.
 * Содержит унифицированные структуры данных, используемые несколькими агентами.
 */
public final class AgentResults {

    private AgentResults() {
        // Утилитный класс
    }

    // ==================== Similarity Results ====================

    /**
     * Результат анализа сходства тест-кейсов.
     * Mutable класс для совместимости с существующим кодом.
     */
    @lombok.Data
    public static class SimilarityResult {
        private UUID testCaseId;
        private String testCaseTitle;
        private double overallSimilarity;
        private double titleSimilarity;
        private double descriptionSimilarity;
        private double stepsSimilarity;
        private String similarityLevel;
        private List<String> matchReasons;
        private String aiRelation;
        private String aiReason;
        private UUID sourceTestCaseId;
        private String sourceTestCaseTitle;

        /**
         * Создаёт результат с минимальными данными.
         */
        public static SimilarityResult of(UUID testCaseId, String title, double similarity) {
            SimilarityResult result = new SimilarityResult();
            result.setTestCaseId(testCaseId);
            result.setTestCaseTitle(title);
            result.setOverallSimilarity(similarity);
            result.setSimilarityLevel(determineLevel(similarity));
            return result;
        }

        /**
         * Определяет уровень сходства.
         */
        public static String determineLevel(double similarity) {
            if (similarity >= 0.85) return "HIGH";
            if (similarity >= 0.65) return "MEDIUM";
            if (similarity >= 0.45) return "LOW";
            return "NONE";
        }
    }

    // ==================== Impact Results ====================

    /**
     * Результат анализа влияния изменений на тест-кейс.
     */
    public record ImpactResult(
            UUID testCaseId,
            String testCaseTitle,
            String testCaseType,
            String testCasePriority,
            String testCaseStatus,
            double impactScore,
            String impactLevel,
            List<String> affectedFiles,
            List<String> impactReasons,
            String regressionRisk,
            String recommendedAction
    ) {
        /**
         * Создаёт результат с базовыми данными.
         */
        public static ImpactResult of(UUID testCaseId, String title, double score) {
            return new ImpactResult(
                    testCaseId, title,
                    null, null, null,
                    score, determineLevel(score),
                    List.of(), List.of(),
                    null, null
            );
        }

        /**
         * Определяет уровень влияния.
         */
        public static String determineLevel(double score) {
            if (score >= 0.7) return "HIGH";
            if (score >= 0.4) return "MEDIUM";
            if (score >= 0.1) return "LOW";
            return "NONE";
        }

        /**
         * Определяет рекомендуемое действие.
         */
        public static String determineAction(String impactLevel) {
            return switch (impactLevel) {
                case "HIGH" -> "Обязательно выполнить в первую очередь";
                case "MEDIUM" -> "Включить в регрессионный набор";
                case "LOW" -> "Выполнить при наличии времени";
                default -> "Мониторинг не требуется";
            };
        }
    }

    /**
     * Рекомендация по влиянию изменений.
     */
    public record ImpactRecommendation(
            String type,
            String priority,
            String title,
            String description,
            List<UUID> affectedTestCases
    ) {
        /**
         * Создаёт рекомендацию по приоритету.
         */
        public static ImpactRecommendation priority(int highImpactCount, List<UUID> testCaseIds) {
            return new ImpactRecommendation(
                    "PRIORITY",
                    "HIGH",
                    "Приоритетное тестирование",
                    String.format("Выявлено %d тест-кейсов с высоким влиянием. Рекомендуется выполнить их в первую очередь.", highImpactCount),
                    testCaseIds
            );
        }

        /**
         * Создаёт рекомендацию по регрессии.
         */
        public static ImpactRecommendation regression(int mediumImpactCount) {
            return new ImpactRecommendation(
                    "REGRESSION",
                    "MEDIUM",
                    "Регрессионный набор",
                    String.format("Рекомендуется включить %d тест-кейсов среднего влияния в регрессионный набор.", mediumImpactCount),
                    List.of()
            );
        }

        /**
         * Создаёт рекомендацию по безопасности.
         */
        public static ImpactRecommendation security() {
            return new ImpactRecommendation(
                    "SECURITY",
                    "HIGH",
                    "Тесты безопасности",
                    "Изменения затрагивают тесты безопасности. Требуется тщательная проверка.",
                    List.of()
            );
        }
    }

    // ==================== Priority Results ====================

    /**
     * Результат анализа контента тест-кейса.
     */
    public record ContentAnalysisResult(
            double contentScore,
            String businessImpact,
            List<String> riskFactors
    ) {
        /**
         * Создаёт результат анализа с значениями по умолчанию.
         */
        public static ContentAnalysisResult defaultAnalysis() {
            return new ContentAnalysisResult(0.5, "Не удалось выполнить анализ", List.of());
        }
    }

    /**
     * Результат анализа приоритета тест-кейса.
     * Mutable класс для совместимости с существующим кодом.
     */
    @lombok.Data
    public static class PriorityAnalysis {
        private double typeScore;
        private String currentPriority;
        private double executionScore;
        private double contentScore;
        private String businessImpact;
        private List<String> riskFactors = new ArrayList<>();

        /**
         * Создаёт анализ с значениями по умолчанию.
         */
        public static PriorityAnalysis defaultAnalysis() {
            PriorityAnalysis analysis = new PriorityAnalysis();
            analysis.setTypeScore(0.5);
            analysis.setCurrentPriority("MEDIUM");
            analysis.setExecutionScore(0.5);
            analysis.setContentScore(0.5);
            analysis.setBusinessImpact("Не удалось выполнить анализ");
            analysis.setRiskFactors(List.of());
            return analysis;
        }
    }

    /**
     * Рекомендация по приоритету.
     * Mutable класс для совместимости с существующим кодом.
     */
    @lombok.Data
    public static class PriorityRecommendation {
        private String recommendedPriority;
        private String currentPriority;
        private boolean changeNeeded;
        private int confidence;
        private double weightedScore;
        private List<String> reasons = new ArrayList<>();

        /**
         * Создаёт рекомендацию на основе взвешенного балла.
         */
        public static PriorityRecommendation fromScore(double weightedScore, String currentPriority) {
            String recommended = determinePriority(weightedScore);
            PriorityRecommendation rec = new PriorityRecommendation();
            rec.setRecommendedPriority(recommended);
            rec.setCurrentPriority(currentPriority);
            rec.setChangeNeeded(!recommended.equals(currentPriority));
            rec.setConfidence(determineConfidence(weightedScore));
            rec.setWeightedScore(weightedScore);
            return rec;
        }

        private static String determinePriority(double score) {
            if (score >= 0.8) return "HIGH";
            if (score >= 0.6) return "MEDIUM";
            return "LOW";
        }

        private static int determineConfidence(double score) {
            if (score >= 0.8 || score < 0.4) return 90;
            return 75;
        }
    }

    // ==================== Clustering Results ====================

    /**
     * Информация о кластере тест-кейсов.
     */
    public record ClusterInfo(
            String name,
            String description,
            List<UUID> testCaseIds,
            String commonTheme,
            List<String> testTypes,
            String priority
    ) {
        /**
         * Создаёт кластер с минимальными данными.
         */
        public static ClusterInfo of(String name, List<UUID> testCaseIds) {
            return new ClusterInfo(
                    name, null, testCaseIds,
                    null, List.of(), null
            );
        }
    }

    /**
     * Результат кластеризации.
     */
    public record ClusteringResult(
            List<ClusterInfo> clusters,
            int clusterCount,
            List<UUID> outliers,
            double avgClusterSize,
            List<String> recommendations
    ) {
        /**
         * Создаёт пустой результат.
         */
        public static ClusteringResult empty() {
            return new ClusteringResult(
                    List.of(), 0, List.of(), 0.0, List.of()
            );
        }
    }

    // ==================== Coverage Results ====================

    /**
     * Пробел в покрытии тестами.
     */
    public record CoverageGap(
            String area,
            String severity,
            String description,
            String recommendation
    ) {
        /**
         * Создаёт пробел высокой критичности.
         */
        public static CoverageGap high(String area, String description, String recommendation) {
            return new CoverageGap(area, "HIGH", description, recommendation);
        }

        /**
         * Создаёт пробел средней критичности.
         */
        public static CoverageGap medium(String area, String description, String recommendation) {
            return new CoverageGap(area, "MEDIUM", description, recommendation);
        }
    }

    /**
     * Результат анализа покрытия.
     */
    public record CoverageAnalysis(
            int overallCoverage,
            Map<String, Integer> coverageByType,
            List<CoverageGap> gaps,
            int gapsCount,
            List<String> recommendations,
            List<String> riskAreas
    ) {
        /**
         * Создаёт результат с базовыми данными.
         */
        public static CoverageAnalysis of(int coverage, List<CoverageGap> gaps) {
            return new CoverageAnalysis(
                    coverage,
                    Map.of(),
                    gaps,
                    gaps.size(),
                    List.of(),
                    List.of()
            );
        }
    }

    // ==================== Review Results ====================

    /**
     * Проблема в тест-кейсе, выявленная при ревью.
     */
    public record ReviewIssue(
            String severity,
            String type,
            String description,
            String suggestion
    ) {
        /**
         * Создаёт критическую проблему.
         */
        public static ReviewIssue critical(String type, String description, String suggestion) {
            return new ReviewIssue("CRITICAL", type, description, suggestion);
        }

        /**
         * Создаёт проблему высокого приоритета.
         */
        public static ReviewIssue high(String type, String description, String suggestion) {
            return new ReviewIssue("HIGH", type, description, suggestion);
        }
    }

    /**
     * Результат ревью тест-кейса.
     */
    public record ReviewResult(
            int qualityScore,
            String overallAssessment,
            List<String> strengths,
            List<ReviewIssue> issues,
            int issuesCount,
            int criticalIssuesCount,
            List<String> recommendations,
            Map<String, Boolean> completeness,
            Map<String, Boolean> testCoverage
    ) {
        /**
         * Создаёт результат с минимальными данными.
         */
        public static ReviewResult of(int qualityScore, String assessment) {
            return new ReviewResult(
                    qualityScore, assessment,
                    List.of(), List.of(), 0, 0,
                    List.of(), Map.of(), Map.of()
            );
        }
    }

    // ==================== Quality Gate Results ====================

    /**
     * Критерий качества.
     */
    public record QualityCriterion(
            String name,
            String description,
            double currentValue,
            double targetValue,
            boolean passed,
            String status
    ) {
        /**
         * Создаёт пройденный критерий.
         */
        public static QualityCriterion passed(String name, double current, double target) {
            return new QualityCriterion(name, null, current, target, true, "PASSED");
        }

        /**
         * Создаёт непройденный критерий.
         */
        public static QualityCriterion failed(String name, double current, double target) {
            return new QualityCriterion(name, null, current, target, false, "FAILED");
        }
    }

    /**
     * Результат оценки качества (Quality Gate).
     */
    public record QualityGateResult(
            boolean overallPassed,
            String decision,
            List<QualityCriterion> criteria,
            int passedCount,
            int failedCount,
            double overallScore,
            List<String> blockers,
            List<String> recommendations
    ) {
        /**
         * Создаёт пройденный результат.
         */
        public static QualityGateResult passed(List<QualityCriterion> criteria) {
            return new QualityGateResult(
                    true, "PASS",
                    criteria,
                    (int) criteria.stream().filter(QualityCriterion::passed).count(),
                    (int) criteria.stream().filter(c -> !c.passed()).count(),
                    criteria.stream().mapToDouble(QualityCriterion::currentValue).average().orElse(0),
                    List.of(), List.of()
            );
        }

        /**
         * Создаёт непройденный результат.
         */
        public static QualityGateResult failed(List<QualityCriterion> criteria, List<String> blockers) {
            return new QualityGateResult(
                    false, "FAIL",
                    criteria,
                    (int) criteria.stream().filter(QualityCriterion::passed).count(),
                    (int) criteria.stream().filter(c -> !c.passed()).count(),
                    criteria.stream().mapToDouble(QualityCriterion::currentValue).average().orElse(0),
                    blockers, List.of()
            );
        }
    }

    // ==================== Test Debt Results ====================

    /**
     * Элемент тестового техдолга.
     */
    public record TestDebtItem(
            UUID testCaseId,
            String testCaseTitle,
            String debtType,
            String severity,
            String description,
            String impact,
            int estimatedEffortHours,
            String recommendation
    ) {
        /**
         * Создаёт элемент техдолга.
         */
        public static TestDebtItem of(UUID id, String title, String type, String severity) {
            return new TestDebtItem(id, title, type, severity, null, null, 0, null);
        }
    }

    /**
     * Результат анализа тестового техдолга.
     */
    public record TestDebtResult(
            List<TestDebtItem> items,
            int totalItems,
            int criticalCount,
            int highCount,
            int totalEffortHours,
            List<String> recommendations
    ) {
        /**
         * Создаёт пустой результат.
         */
        public static TestDebtResult empty() {
            return new TestDebtResult(List.of(), 0, 0, 0, 0, List.of());
        }
    }
}
