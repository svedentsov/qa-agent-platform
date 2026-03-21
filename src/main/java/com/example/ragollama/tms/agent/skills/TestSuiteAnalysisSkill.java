package com.example.ragollama.tms.agent.skills;

import com.example.ragollama.tms.agent.tools.AgentTool;
import com.example.ragollama.tms.agent.tools.QualityMetricsTool;
import com.example.ragollama.tms.agent.tools.StatisticsCalculatorTool;
import com.example.ragollama.tms.domain.testcase.entity.TestCase;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для комплексного анализа тестового набора (test suite).
 * <p>
 * Предоставляет структурированный анализ покрытия и качества набора тестов:
 * - Статистика по приоритетам, типам, статусам
 * - Метрики качества (pass rate, coverage score, risk assessment)
 * - Анализ баланса тестов (позитивные/негативные/граничные)
 * - Оценка автоматизации
 * - Рекомендации по улучшению
 * <p>
 * Переиспользуется в:
 * - TestSuiteOptimizer - для анализа текущего набора перед оптимизацией
 * - TestRunAnalytics - для анализа результатов прогонов
 */
@Slf4j
@Component
public class TestSuiteAnalysisSkill implements AgentSkill<TestSuiteAnalysisSkill.Context, TestSuiteAnalysisSkill.Result> {

    public static final String NAME = "test-suite-analysis";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Выполняет комплексный анализ тестового набора: статистика, метрики качества, покрытие, риски и рекомендации";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(QualityMetricsTool.NAME, StatisticsCalculatorTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        QualityMetricsTool qualityTool = (QualityMetricsTool) tools.get(QualityMetricsTool.NAME);
        StatisticsCalculatorTool statsTool = (StatisticsCalculatorTool) tools.get(StatisticsCalculatorTool.NAME);

        return analyzeSuite(context, qualityTool, statsTool);
    }

    private Mono<Result> analyzeSuite(
            Context context,
            QualityMetricsTool qualityTool,
            StatisticsCalculatorTool statsTool) {

        List<TestCase> testCases = context.testCases();

        if (testCases == null || testCases.isEmpty()) {
            return Mono.just(Result.error("No test cases provided for analysis"));
        }

        // Сбор статистики по тест-кейсам
        Map<String, Object> statistics = collectStatistics(testCases);

        // Подготовка входных данных для метрик качества
        QualityMetricsTool.Input qualityInput = buildQualityInput(testCases, context);

        return qualityTool.execute(qualityInput)
                .flatMap(qualityOutput -> {
                    if (!qualityOutput.success()) {
                        return Mono.just(Result.error(qualityOutput.error()));
                    }

                    // Дополнительный анализ структуры набора
                    Map<String, Object> structureAnalysis = analyzeStructure(testCases);

                    // Генерация рекомендаций на основе анализа
                    List<String> recommendations = generateRecommendations(
                            testCases, qualityOutput, structureAnalysis);

                    // Определение пригодности набора для различных целей
                    Map<String, Boolean> suitability = assessSuitability(
                            testCases, qualityOutput, structureAnalysis);

                    return Mono.just(Result.builder()
                            .success(true)
                            .totalTests(testCases.size())
                            .statistics(statistics)
                            .qualityMetrics(qualityOutput.metrics())
                            .passRate(qualityOutput.passRate())
                            .overallScore(qualityOutput.overallScore())
                            .riskLevel(qualityOutput.riskAssessment().overallRisk())
                            .structureAnalysis(structureAnalysis)
                            .recommendations(recommendations)
                            .suitability(suitability)
                            .qualityGateStatus(qualityOutput.gateStatus() != null ? qualityOutput.gateStatus().name() : null)
                            .build());
                });
    }

    /**
     * Собирает статистику по тест-кейсам.
     */
    private Map<String, Object> collectStatistics(List<TestCase> testCases) {
        Map<String, Object> stats = new LinkedHashMap<>();

        // Общее количество
        stats.put("total", testCases.size());

        // По приоритетам
        Map<String, Long> byPriority = testCases.stream()
                .collect(Collectors.groupingBy(
                        tc -> tc.getPriority() != null ? tc.getPriority().name() : "UNKNOWN",
                        Collectors.counting()));
        stats.put("byPriority", byPriority);

        // По типам
        Map<String, Long> byType = testCases.stream()
                .collect(Collectors.groupingBy(
                        tc -> tc.getType() != null ? tc.getType().name() : "UNKNOWN",
                        Collectors.counting()));
        stats.put("byType", byType);

        // По статусам
        Map<String, Long> byStatus = testCases.stream()
                .collect(Collectors.groupingBy(
                        tc -> tc.getStatus() != null ? tc.getStatus().name() : "UNKNOWN",
                        Collectors.counting()));
        stats.put("byStatus", byStatus);

        // Автоматизированные vs Ручные
        long automated = testCases.stream().filter(TestCase::isAutomated).count();
        stats.put("automated", automated);
        stats.put("manual", testCases.size() - automated);
        stats.put("automationRate", testCases.size() > 0
                ? Math.round((double) automated / testCases.size() * 100.0 * 100.0) / 100.0
                : 0.0);

        return stats;
    }

    /**
     * Анализирует структуру тестового набора.
     */
    private Map<String, Object> analyzeStructure(List<TestCase> testCases) {
        Map<String, Object> structure = new LinkedHashMap<>();

        // Анализ по типам тестов (позитивные, негативные, граничные)
        long positive = testCases.stream()
                .filter(tc -> tc.getTitle() != null &&
                        (tc.getTitle().toLowerCase().contains("valid") ||
                                tc.getTitle().toLowerCase().contains("success") ||
                                tc.getTitle().toLowerCase().contains("positive")))
                .count();

        long negative = testCases.stream()
                .filter(tc -> tc.getTitle() != null &&
                        (tc.getTitle().toLowerCase().contains("invalid") ||
                                tc.getTitle().toLowerCase().contains("error") ||
                                tc.getTitle().toLowerCase().contains("negative") ||
                                tc.getTitle().toLowerCase().contains("fail")))
                .count();

        long edgeCase = testCases.stream()
                .filter(tc -> tc.getTitle() != null &&
                        (tc.getTitle().toLowerCase().contains("edge") ||
                                tc.getTitle().toLowerCase().contains("boundary") ||
                                tc.getTitle().toLowerCase().contains("corner")))
                .count();

        structure.put("positiveTests", positive);
        structure.put("negativeTests", negative);
        structure.put("edgeCaseTests", edgeCase);
        structure.put("unclassifiedTests", testCases.size() - positive - negative - edgeCase);

        // Анализ покрытия по типам функциональности
        Set<String> uniqueTypes = testCases.stream()
                .map(TestCase::getType)
                .filter(Objects::nonNull)
                .map(TestType::name)
                .collect(Collectors.toSet());
        structure.put("coveredTestTypes", uniqueTypes);
        structure.put("typeCoverageCount", uniqueTypes.size());

        // Проверка наличия критических тестов
        long criticalPriority = testCases.stream()
                .filter(tc -> Priority.CRITICAL.equals(tc.getPriority()))
                .count();
        structure.put("criticalPriorityCount", criticalPriority);

        // Оценка разнообразия тестов
        double diversityScore = calculateDiversityScore(testCases);
        structure.put("diversityScore", diversityScore);

        return structure;
    }

    /**
     * Вычисляет оценку разнообразия тестов.
     */
    private double calculateDiversityScore(List<TestCase> testCases) {
        if (testCases.isEmpty()) {
            return 0.0;
        }

        // Учитываем разнообразие по типам, приоритетам и статусам
        long uniqueTypes = testCases.stream()
                .map(TestCase::getType)
                .filter(Objects::nonNull)
                .distinct()
                .count();

        long uniquePriorities = testCases.stream()
                .map(TestCase::getPriority)
                .filter(Objects::nonNull)
                .distinct()
                .count();

        // Нормализация: максимум 5 типов и 4 приоритета
        double typeScore = Math.min(uniqueTypes, 5) / 5.0 * 50;
        double priorityScore = Math.min(uniquePriorities, 4) / 4.0 * 30;

        // Бонус за наличие негативных и граничных тестов
        long negativeAndEdge = testCases.stream()
                .filter(tc -> tc.getTitle() != null && (
                        tc.getTitle().toLowerCase().contains("negative") ||
                                tc.getTitle().toLowerCase().contains("edge") ||
                                tc.getTitle().toLowerCase().contains("boundary") ||
                                tc.getTitle().toLowerCase().contains("invalid") ||
                                tc.getTitle().toLowerCase().contains("error")))
                .count();

        double edgeBonus = Math.min(negativeAndEdge * 10, 20);

        return Math.round((typeScore + priorityScore + edgeBonus) * 100.0) / 100.0;
    }

    /**
     * Строит входные данные для QualityMetricsTool.
     */
    private QualityMetricsTool.Input buildQualityInput(List<TestCase> testCases, Context context) {
        // Подсчёт по приоритетам
        long critical = testCases.stream()
                .filter(tc -> Priority.CRITICAL.equals(tc.getPriority()))
                .count();
        long high = testCases.stream()
                .filter(tc -> Priority.HIGH.equals(tc.getPriority()))
                .count();
        long medium = testCases.stream()
                .filter(tc -> Priority.MEDIUM.equals(tc.getPriority()) || tc.getPriority() == null)
                .count();
        long low = testCases.stream()
                .filter(tc -> Priority.LOW.equals(tc.getPriority()))
                .count();

        // Подсчёт по типам (позитивные, негативные, граничные)
        long positive = testCases.stream()
                .filter(tc -> tc.getTitle() != null &&
                        (tc.getTitle().toLowerCase().contains("valid") ||
                                tc.getTitle().toLowerCase().contains("success") ||
                                tc.getTitle().toLowerCase().contains("positive")))
                .count();

        long negative = testCases.stream()
                .filter(tc -> tc.getTitle() != null &&
                        (tc.getTitle().toLowerCase().contains("invalid") ||
                                tc.getTitle().toLowerCase().contains("error") ||
                                tc.getTitle().toLowerCase().contains("negative") ||
                                tc.getTitle().toLowerCase().contains("fail")))
                .count();

        long edgeCase = testCases.stream()
                .filter(tc -> tc.getTitle() != null &&
                        (tc.getTitle().toLowerCase().contains("edge") ||
                                tc.getTitle().toLowerCase().contains("boundary") ||
                                tc.getTitle().toLowerCase().contains("corner")))
                .count();

        // Подсчёт по типам тестов (Security, Integration)
        long security = testCases.stream()
                .filter(tc -> tc.getType() != null &&
                        tc.getType().name().contains("SECURITY"))
                .count();

        long integration = testCases.stream()
                .filter(tc -> tc.getType() != null &&
                        (tc.getType().name().contains("INTEGRATION") ||
                                tc.getType().name().contains("E2E")))
                .count();

        long automated = testCases.stream()
                .filter(TestCase::isAutomated)
                .count();

        // Используем переданные результаты тестов или значения по умолчанию
        int passed = context.passedTests() != null ? context.passedTests() : testCases.size();
        int failed = context.failedTests() != null ? context.failedTests() : 0;
        int skipped = context.skippedTests() != null ? context.skippedTests() : 0;

        return QualityMetricsTool.Input.full(
                testCases.size(),
                passed,
                failed,
                skipped,
                critical,
                high,
                medium,
                low,
                positive,
                negative,
                edgeCase,
                security,
                integration,
                automated
        );
    }

    /**
     * Генерирует рекомендации на основе анализа.
     */
    private List<String> generateRecommendations(
            List<TestCase> testCases,
            QualityMetricsTool.Output qualityOutput,
            Map<String, Object> structure) {

        List<String> recommendations = new ArrayList<>();

        // Добавляем рекомендации от QualityMetricsTool
        recommendations.addAll(qualityOutput.recommendations());

        // Дополнительные рекомендации на основе структуры

        // Проверка баланса тестов
        long positive = (Long) structure.getOrDefault("positiveTests", 0L);
        long negative = (Long) structure.getOrDefault("negativeTests", 0L);
        long edgeCase = (Long) structure.getOrDefault("edgeCaseTests", 0L);

        if (testCases.size() > 10) {
            double negativeRatio = (double) negative / testCases.size();
            if (negativeRatio < 0.15) {
                recommendations.add("Рекомендуется добавить больше негативных тестов (текущий ratio: " +
                        String.format("%.1f%%", negativeRatio * 100) + ")");
            }

            double edgeRatio = (double) edgeCase / testCases.size();
            if (edgeRatio < 0.1) {
                recommendations.add("Рекомендуется добавить граничные тесты (текущий ratio: " +
                        String.format("%.1f%%", edgeRatio * 100) + ")");
            }
        }

        // Проверка покрытия приоритетов
        long criticalCount = (Long) structure.getOrDefault("criticalPriorityCount", 0L);
        if (criticalCount == 0 && testCases.size() > 5) {
            recommendations.add("Тестовый набор не содержит тестов с критическим приоритетом");
        }

        // Проверка разнообразия
        Double diversityScore = (Double) structure.get("diversityScore");
        if (diversityScore != null && diversityScore < 50) {
            recommendations.add("Низкое разнообразие тестов (score: " +
                    String.format("%.1f", diversityScore) + "). Рекомендуется расширить типы и приоритеты");
        }

        // Проверка автоматизации
        long automated = testCases.stream().filter(TestCase::isAutomated).count();
        double automationRate = (double) automated / testCases.size();
        if (automationRate < 0.3 && testCases.size() > 20) {
            recommendations.add("Низкий уровень автоматизации: " +
                    String.format("%.1f%%", automationRate * 100) + ". Рассмотрите автоматизацию стабильных тестов");
        }

        return recommendations;
    }

    /**
     * Оценивает пригодность набора для различных целей.
     */
    private Map<String, Boolean> assessSuitability(
            List<TestCase> testCases,
            QualityMetricsTool.Output qualityOutput,
            Map<String, Object> structure) {

        Map<String, Boolean> suitability = new LinkedHashMap<>();

        // Пригодность для CI/CD (высокий pass rate, достаточная автоматизация)
        boolean ciSuitable = qualityOutput.passRate() >= 85 &&
                testCases.stream().filter(TestCase::isAutomated).count() >= testCases.size() * 0.5;
        suitability.put("ciCd", ciSuitable);

        // Пригодность для регрессионного тестирования
        long criticalHigh = testCases.stream()
                .filter(tc -> Priority.CRITICAL.equals(tc.getPriority()) ||
                        Priority.HIGH.equals(tc.getPriority()))
                .count();
        boolean regressionSuitable = criticalHigh >= 10 &&
                qualityOutput.passRate() >= 70;
        suitability.put("regression", regressionSuitable);

        // Пригодность для smoke-тестирования
        boolean smokeSuitable = testCases.size() >= 5 && testCases.size() <= 50 &&
                qualityOutput.passRate() >= 90;
        suitability.put("smoke", smokeSuitable);

        // Пригодность для security-тестирования
        long securityTests = (Long) structure.getOrDefault("positiveTests", 0L) +
                (Long) structure.getOrDefault("negativeTests", 0L);
        // Простая проверка - если есть тесты с security в названии типа
        boolean securitySuitable = testCases.stream()
                .anyMatch(tc -> tc.getType() != null &&
                        tc.getType().name().contains("SECURITY"));
        suitability.put("security", securitySuitable);

        // Пригодность для интеграционного тестирования
        boolean integrationSuitable = testCases.stream()
                .anyMatch(tc -> tc.getType() != null &&
                        (tc.getType().name().contains("INTEGRATION") ||
                                tc.getType().name().contains("E2E")));
        suitability.put("integration", integrationSuitable);

        return suitability;
    }

    // ==================== Context & Result ====================

    /**
     * Контекст выполнения для анализа тестового набора.
     */
    public record Context(
            /**
             * Список тест-кейсов для анализа.
             */
            List<TestCase> testCases,
            /**
             * Количество пройденных тестов (опционально, для расчёта pass rate).
             */
            Integer passedTests,
            /**
             * Количество упавших тестов (опционально).
             */
            Integer failedTests,
            /**
             * Количество пропущенных тестов (опционально).
             */
            Integer skippedTests,
            /**
             * Цель анализа (опционально).
             */
            String analysisGoal
    ) {
        /**
         * Создаёт контекст с только тест-кейсами.
         */
        public static Context forTestCases(List<TestCase> testCases) {
            return new Context(testCases, null, null, null, null);
        }

        /**
         * Создаёт контекст с результатами тестов.
         */
        public static Context withResults(List<TestCase> testCases, int passed, int failed, int skipped) {
            return new Context(testCases, passed, failed, skipped, null);
        }
    }

    /**
     * Результат анализа тестового набора.
     */
    public static class Result {
        private boolean success;
        private String error;
        private int totalTests;
        private Map<String, Object> statistics;
        private Map<String, Object> qualityMetrics;
        private double passRate;
        private double overallScore;
        private String riskLevel;
        private Map<String, Object> structureAnalysis;
        private List<String> recommendations;
        private Map<String, Boolean> suitability;
        private String qualityGateStatus;

        // Getters
        public boolean success() {
            return success;
        }

        public String error() {
            return error;
        }

        public int totalTests() {
            return totalTests;
        }

        public Map<String, Object> statistics() {
            return statistics;
        }

        public Map<String, Object> qualityMetrics() {
            return qualityMetrics;
        }

        public double passRate() {
            return passRate;
        }

        public double overallScore() {
            return overallScore;
        }

        public String riskLevel() {
            return riskLevel;
        }

        public Map<String, Object> structureAnalysis() {
            return structureAnalysis;
        }

        public List<String> recommendations() {
            return recommendations;
        }

        public Map<String, Boolean> suitability() {
            return suitability;
        }

        public String qualityGateStatus() {
            return qualityGateStatus;
        }

        // Builder
        public static Builder builder() {
            return new Builder();
        }

        public static Result error(String errorMessage) {
            Result r = new Result();
            r.success = false;
            r.error = errorMessage;
            return r;
        }

        public static class Builder {
            private final Result result = new Result();

            public Builder success(boolean success) {
                result.success = success;
                return this;
            }

            public Builder totalTests(int totalTests) {
                result.totalTests = totalTests;
                return this;
            }

            public Builder statistics(Map<String, Object> statistics) {
                result.statistics = statistics;
                return this;
            }

            public Builder qualityMetrics(Map<String, Object> qualityMetrics) {
                result.qualityMetrics = qualityMetrics;
                return this;
            }

            public Builder passRate(double passRate) {
                result.passRate = passRate;
                return this;
            }

            public Builder overallScore(double overallScore) {
                result.overallScore = overallScore;
                return this;
            }

            public Builder riskLevel(String riskLevel) {
                result.riskLevel = riskLevel;
                return this;
            }

            public Builder structureAnalysis(Map<String, Object> structureAnalysis) {
                result.structureAnalysis = structureAnalysis;
                return this;
            }

            public Builder recommendations(List<String> recommendations) {
                result.recommendations = recommendations;
                return this;
            }

            public Builder suitability(Map<String, Boolean> suitability) {
                result.suitability = suitability;
                return this;
            }

            public Builder qualityGateStatus(String qualityGateStatus) {
                result.qualityGateStatus = qualityGateStatus;
                return this;
            }

            public Result build() {
                return result;
            }
        }
    }
}
