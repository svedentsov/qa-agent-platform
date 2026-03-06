package com.example.ragollama.tms.application.service.agents.tools;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tool для расчёта метрик качества тестирования.
 * Атомарная, детерминированная операция без использования LLM.
 * <p>
 * Используется в:
 * - TestCaseQualityGateAgent
 * - TestReportGenerator
 * - ReleaseReadinessAgent
 */
@Slf4j
@Component
public class QualityMetricsTool implements AgentTool<QualityMetricsTool.Input, QualityMetricsTool.Output> {

    public static final String NAME = "quality-metrics";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Рассчитывает метрики качества тестирования: pass rate, coverage score, risk assessment";
    }

    @Override
    public Mono<Output> execute(Input input) {
        return Mono.fromCallable(() -> calculateMetrics(input));
    }

    private Output calculateMetrics(Input input) {
        // Pass Rate
        int totalRun = input.passedTests() + input.failedTests() + input.skippedTests();
        double passRate = totalRun > 0
                ? (double) input.passedTests() / totalRun * 100
                : 0;

        // Coverage Score (на основе количества тестов и покрытия типов)
        double coverageScore = calculateCoverageScore(input);

        // Test Balance Score (баланс между позитивными и негативными тестами)
        double testBalanceScore = calculateTestBalanceScore(input);

        // Automation Score
        double automationScore = calculateAutomationScore(input);

        // Priority Distribution Score
        double priorityScore = calculatePriorityScore(input);

        // Overall Quality Score (взвешенная сумма)
        double overallScore = calculateOverallScore(
                passRate, coverageScore, testBalanceScore, automationScore, priorityScore, input);

        // Risk Assessment
        RiskAssessment risk = assessRisk(input, passRate, coverageScore, overallScore);

        // Recommendations
        List<String> recommendations = generateRecommendations(input, passRate, coverageScore, automationScore);

        // Quality Gate Status
        QualityGateStatus gateStatus = determineGateStatus(input, passRate, overallScore, risk);

        return new Output(
                true,
                null,
                passRate,
                coverageScore,
                testBalanceScore,
                automationScore,
                priorityScore,
                overallScore,
                risk,
                recommendations,
                gateStatus,
                buildMetricsMap(passRate, coverageScore, testBalanceScore, automationScore, priorityScore, overallScore)
        );
    }

    private double calculateCoverageScore(Input input) {
        double score = 0;

        // Базовое покрытие (количество тестов)
        if (input.totalTestCases() >= 100) {
            score += 30;
        } else if (input.totalTestCases() >= 50) {
            score += 20;
        } else if (input.totalTestCases() >= 20) {
            score += 10;
        }

        // Покрытие типов тестирования
        int typesCovered = 0;
        if (input.positiveTests() > 0) typesCovered++;
        if (input.negativeTests() > 0) typesCovered++;
        if (input.edgeCaseTests() > 0) typesCovered++;
        if (input.securityTests() > 0) typesCovered++;
        if (input.integrationTests() > 0) typesCovered++;

        score += typesCovered * 10; // Максимум 50

        // Покрытие приоритетов (CRITICAL не определён, используем HIGH)
        if (input.highPriorityTests() > 0) score += 20;

        return Math.min(100, score);
    }

    private double calculateTestBalanceScore(Input input) {
        long positive = input.positiveTests();
        long negative = input.negativeTests();
        long edgeCase = input.edgeCaseTests();

        if (positive + negative + edgeCase == 0) {
            return 0;
        }

        // Идеальное соотношение: 60% позитивных, 30% негативных, 10% граничных
        long total = positive + negative + edgeCase;

        double positiveRatio = (double) positive / total;
        double negativeRatio = (double) negative / total;
        double edgeCaseRatio = (double) edgeCase / total;

        // Оценка близости к идеальному соотношению
        double positiveScore = 100 - Math.abs(positiveRatio - 0.6) * 100;
        double negativeScore = 100 - Math.abs(negativeRatio - 0.3) * 100;
        double edgeCaseScore = 100 - Math.abs(edgeCaseRatio - 0.1) * 100;

        return (positiveScore + negativeScore + edgeCaseScore) / 3;
    }

    private double calculateAutomationScore(Input input) {
        if (input.totalTestCases() == 0) {
            return 0;
        }

        double automationRate = (double) input.automatedTests() / input.totalTestCases() * 100;

        // Шкала оценки автоматизации
        if (automationRate >= 80) return 100;
        if (automationRate >= 60) return 80;
        if (automationRate >= 40) return 60;
        if (automationRate >= 20) return 40;
        return automationRate / 20 * 20;
    }

    private double calculatePriorityScore(Input input) {
        long total = input.criticalTests() + input.highPriorityTests() +
                input.mediumPriorityTests() + input.lowPriorityTests();

        if (total == 0) {
            return 0;
        }

        // Проверяем распределение приоритетов
        double criticalRatio = (double) input.criticalTests() / total;
        double highRatio = (double) input.highPriorityTests() / total;

        // Хорошее распределение: 10-20% критических, 20-30% высоких
        double criticalScore = 100 - Math.abs(criticalRatio - 0.15) * 200;
        double highScore = 100 - Math.abs(highRatio - 0.25) * 200;

        return Math.max(0, (criticalScore + highScore) / 2);
    }

    private double calculateOverallScore(
            double passRate,
            double coverageScore,
            double testBalanceScore,
            double automationScore,
            double priorityScore,
            Input input) {

        // Веса для расчёта общего скора
        double[] weights = input.customWeights() != null
                ? input.customWeights()
                : new double[]{0.30, 0.25, 0.15, 0.15, 0.15}; // passRate, coverage, balance, automation, priority

        return passRate * weights[0] +
                coverageScore * weights[1] +
                testBalanceScore * weights[2] +
                automationScore * weights[3] +
                priorityScore * weights[4];
    }

    private RiskAssessment assessRisk(Input input, double passRate, double coverageScore, double overallScore) {
        List<RiskItem> risks = new ArrayList<>();
        String overallRisk;

        // Оценка рисков
        if (passRate < 70) {
            risks.add(new RiskItem("LOW_PASS_RATE", "HIGH",
                    "Низкий pass rate: " + String.format("%.1f%%", passRate)));
        } else if (passRate < 85) {
            risks.add(new RiskItem("LOW_PASS_RATE", "MEDIUM",
                    "Pass rate требует внимания: " + String.format("%.1f%%", passRate)));
        }

        if (coverageScore < 50) {
            risks.add(new RiskItem("LOW_COVERAGE", "HIGH",
                    "Низкое покрытие тестами: " + String.format("%.1f%%", coverageScore)));
        }

        if (input.negativeTests() == 0) {
            risks.add(new RiskItem("NO_NEGATIVE_TESTS", "MEDIUM",
                    "Отсутствуют негативные тесты"));
        }

        if (input.securityTests() == 0) {
            risks.add(new RiskItem("NO_SECURITY_TESTS", "MEDIUM",
                    "Отсутствуют тесты безопасности"));
        }

        if (input.automatedTests() < input.totalTestCases() * 0.3) {
            risks.add(new RiskItem("LOW_AUTOMATION", "LOW",
                    "Низкий уровень автоматизации: " + String.format("%.1f%%",
                            input.totalTestCases() > 0 ? (double) input.automatedTests() / input.totalTestCases() * 100 : 0)));
        }

        if (input.failedTests() > input.totalTestCases() * 0.1) {
            risks.add(new RiskItem("HIGH_FAILURE_RATE", "HIGH",
                    "Высокий процент падений: " + input.failedTests() + " из " + input.totalTestCases()));
        }

        // Определение общего уровня риска
        long highRisks = risks.stream().filter(r -> "HIGH".equals(r.severity())).count();
        long mediumRisks = risks.stream().filter(r -> "MEDIUM".equals(r.severity())).count();

        if (highRisks >= 2 || overallScore < 50) {
            overallRisk = "CRITICAL";
        } else if (highRisks >= 1 || mediumRisks >= 2 || overallScore < 70) {
            overallRisk = "HIGH";
        } else if (mediumRisks >= 1 || overallScore < 85) {
            overallRisk = "MEDIUM";
        } else {
            overallRisk = "LOW";
        }

        return new RiskAssessment(overallRisk, risks);
    }

    private List<String> generateRecommendations(
            Input input,
            double passRate,
            double coverageScore,
            double automationScore) {

        List<String> recommendations = new ArrayList<>();

        if (passRate < 85) {
            recommendations.add("Исправить падающие тесты для достижения pass rate >= 85%");
        }

        if (coverageScore < 70) {
            recommendations.add("Увеличить покрытие тестами, особенно для критического функционала");
        }

        if (input.negativeTests() == 0) {
            recommendations.add("Добавить негативные тесты для проверки обработки ошибок");
        }

        if (input.securityTests() == 0) {
            recommendations.add("Добавить тесты безопасности");
        }

        if (automationScore < 60) {
            recommendations.add("Увеличить уровень автоматизации тестов");
        }

        if (input.criticalTests() == 0 && input.highPriorityTests() == 0) {
            recommendations.add("Определить и добавить тесты высокого приоритета");
        }

        if (recommendations.isEmpty()) {
            recommendations.add("Качество тестирования на хорошем уровне. Продолжать мониторинг.");
        }

        return recommendations;
    }

    private QualityGateStatus determineGateStatus(
            Input input,
            double passRate,
            double overallScore,
            RiskAssessment risk) {

        // Проверка критериев
        boolean passRateOk = passRate >= input.minPassRate();
        boolean scoreOk = overallScore >= input.minOverallScore();
        boolean noCriticalRisks = !"CRITICAL".equals(risk.overallRisk());
        boolean noHighRisksOrAllowed = !"HIGH".equals(risk.overallRisk()) || input.allowHighRisk();

        // Определение статуса
        if (passRateOk && scoreOk && noCriticalRisks) {
            if (noHighRisksOrAllowed) {
                return QualityGateStatus.PASSED;
            } else {
                return QualityGateStatus.CONDITIONAL_PASS;
            }
        } else if (!passRateOk || !noCriticalRisks) {
            return QualityGateStatus.FAILED;
        } else {
            return QualityGateStatus.CONDITIONAL_PASS;
        }
    }

    private Map<String, Object> buildMetricsMap(
            double passRate,
            double coverageScore,
            double testBalanceScore,
            double automationScore,
            double priorityScore,
            double overallScore) {

        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("passRate", Math.round(passRate * 100.0) / 100.0);
        metrics.put("coverageScore", Math.round(coverageScore * 100.0) / 100.0);
        metrics.put("testBalanceScore", Math.round(testBalanceScore * 100.0) / 100.0);
        metrics.put("automationScore", Math.round(automationScore * 100.0) / 100.0);
        metrics.put("priorityScore", Math.round(priorityScore * 100.0) / 100.0);
        metrics.put("overallScore", Math.round(overallScore * 100.0) / 100.0);
        return metrics;
    }

    // ==================== Input & Output ====================

    /**
     * Входные данные для расчёта метрик качества.
     */
    public record Input(
            int totalTestCases,
            int passedTests,
            int failedTests,
            int skippedTests,
            long criticalTests,
            long highPriorityTests,
            long mediumPriorityTests,
            long lowPriorityTests,
            long positiveTests,
            long negativeTests,
            long edgeCaseTests,
            long securityTests,
            long integrationTests,
            long automatedTests,
            double minPassRate,
            double minOverallScore,
            boolean allowHighRisk,
            double[] customWeights
    ) {
        /**
         * Создаёт минимальные входные данные.
         */
        public static Input minimal(int totalTestCases, int passedTests, int failedTests) {
            return new Input(
                    totalTestCases, passedTests, failedTests, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0,
                    85.0, 70.0, false, null
            );
        }

        /**
         * Создаёт полные входные данные.
         */
        public static Input full(
                int totalTestCases,
                int passedTests,
                int failedTests,
                int skippedTests,
                long criticalTests,
                long highPriorityTests,
                long mediumPriorityTests,
                long lowPriorityTests,
                long positiveTests,
                long negativeTests,
                long edgeCaseTests,
                long securityTests,
                long integrationTests,
                long automatedTests) {

            return new Input(
                    totalTestCases, passedTests, failedTests, skippedTests,
                    criticalTests, highPriorityTests, mediumPriorityTests, lowPriorityTests,
                    positiveTests, negativeTests, edgeCaseTests, securityTests, integrationTests,
                    automatedTests,
                    85.0, 70.0, false, null
            );
        }

        /**
         * Устанавливает минимальный pass rate.
         */
        public Input withMinPassRate(double minPassRate) {
            return new Input(
                    totalTestCases, passedTests, failedTests, skippedTests,
                    criticalTests, highPriorityTests, mediumPriorityTests, lowPriorityTests,
                    positiveTests, negativeTests, edgeCaseTests, securityTests, integrationTests,
                    automatedTests,
                    minPassRate, minOverallScore, allowHighRisk, customWeights
            );
        }

        /**
         * Устанавливает минимальный общий балл.
         */
        public Input withMinOverallScore(double minOverallScore) {
            return new Input(
                    totalTestCases, passedTests, failedTests, skippedTests,
                    criticalTests, highPriorityTests, mediumPriorityTests, lowPriorityTests,
                    positiveTests, negativeTests, edgeCaseTests, securityTests, integrationTests,
                    automatedTests,
                    minPassRate, minOverallScore, allowHighRisk, customWeights
            );
        }

        /**
         * Разрешает высокий риск.
         */
        public Input withHighRiskAllowed(boolean allowHighRisk) {
            return new Input(
                    totalTestCases, passedTests, failedTests, skippedTests,
                    criticalTests, highPriorityTests, mediumPriorityTests, lowPriorityTests,
                    positiveTests, negativeTests, edgeCaseTests, securityTests, integrationTests,
                    automatedTests,
                    minPassRate, minOverallScore, allowHighRisk, customWeights
            );
        }

        /**
         * Создаёт Input из списка тест-кейсов.
         */
        public static Input of(java.util.List<?> testCases) {
            int total = testCases != null ? testCases.size() : 0;
            return new Input(
                    total, total, 0, 0,
                    0, 0, 0, 0,
                    0, 0, 0, 0, 0, 0,
                    85.0, 70.0, false, null
            );
        }
    }

    /**
     * Результат расчёта метрик качества.
     */
    public record Output(
            boolean success,
            String error,
            double passRate,
            double coverageScore,
            double testBalanceScore,
            double automationScore,
            double priorityScore,
            double overallScore,
            RiskAssessment riskAssessment,
            List<String> recommendations,
            QualityGateStatus gateStatus,
            Map<String, Object> metrics
    ) {
        /**
         * Результат с ошибкой.
         */
        public static Output error(String error) {
            return new Output(
                    false, error,
                    0, 0, 0, 0, 0, 0,
                    new RiskAssessment("UNKNOWN", List.of()),
                    List.of(),
                    QualityGateStatus.FAILED,
                    Map.of()
            );
        }

        /**
         * Проверяет, пройден ли quality gate.
         */
        public boolean isPassed() {
            return gateStatus == QualityGateStatus.PASSED ||
                    gateStatus == QualityGateStatus.CONDITIONAL_PASS;
        }

        /**
         * Проверяет, есть ли критические риски.
         */
        public boolean hasCriticalRisk() {
            return "CRITICAL".equals(riskAssessment.overallRisk());
        }

        /**
         * Преобразует результат в Map.
         */
        public Map<String, Object> toMap() {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", success);
            result.put("passRate", passRate);
            result.put("coverageScore", coverageScore);
            result.put("testBalanceScore", testBalanceScore);
            result.put("automationScore", automationScore);
            result.put("priorityScore", priorityScore);
            result.put("overallScore", overallScore);
            result.put("gateStatus", gateStatus != null ? gateStatus.name() : null);
            result.put("recommendations", recommendations);
            result.putAll(metrics);
            return result;
        }
    }

    /**
     * Оценка рисков.
     */
    public record RiskAssessment(
            String overallRisk,
            List<RiskItem> risks
    ) {
        public boolean hasRisks() {
            return risks != null && !risks.isEmpty();
        }

        public long highRiskCount() {
            return risks.stream().filter(r -> "HIGH".equals(r.severity())).count();
        }

        public long mediumRiskCount() {
            return risks.stream().filter(r -> "MEDIUM".equals(r.severity())).count();
        }
    }

    /**
     * Элемент риска.
     */
    public record RiskItem(
            String code,
            String severity,
            String description
    ) {
    }

    /**
     * Статус Quality Gate.
     */
    public enum QualityGateStatus {
        PASSED,           // Все критерии пройдены
        CONDITIONAL_PASS, // Пройден с условиями
        FAILED            // Не пройден
    }
}