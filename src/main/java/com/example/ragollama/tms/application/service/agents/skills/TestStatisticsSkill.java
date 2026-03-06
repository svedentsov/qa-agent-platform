package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.StatisticsCalculatorTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для расчёта статистики тестирования.
 * <p>
 * Базовый аналитический скилл, который:
 * - Принимает List<TestCase> или данные о тест-ранах
 * - Рассчитывает статистику (количество, процент успеха/провала)
 * - Использует StatisticsCalculatorTool для вычислений
 * <p>
 * Переиспользуется в:
 * - TestReportGenerator
 * - TestRunAnalytics
 */
@Slf4j
@Component
public class TestStatisticsSkill implements AgentSkill<TestStatisticsSkill.Context, TestStatisticsSkill.Result> {

    public static final String NAME = "test-statistics";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Рассчитывает статистику тестирования: распределение по приоритетам, типам, статусам, процент успеха/провала";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(StatisticsCalculatorTool.NAME);
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        StatisticsCalculatorTool statsTool = (StatisticsCalculatorTool) tools.get(StatisticsCalculatorTool.NAME);

        return calculateStatistics(context, statsTool);
    }

    private Mono<Result> calculateStatistics(Context context, StatisticsCalculatorTool statsTool) {
        // Используем переданные тест-кейсы из контекста
        List<TestCase> testCases = context.testCases();

        // Если тест-кейсы не переданы напрямую, возвращаем ошибку
        if (testCases == null || testCases.isEmpty()) {
            // Пытаемся использовать данные о прогонах
            if (context.testRuns() != null && !context.testRuns().isEmpty()) {
                return calculateFromRuns(context, statsTool);
            }
            return Mono.just(Result.error("No test cases or test runs provided"));
        }

        // Рассчитываем статистику по тест-кейсам
        StatisticsCalculatorTool.Input input = StatisticsCalculatorTool.Input.of(testCases);

        return statsTool.execute(input)
                .map(statsOutput -> {
                    if (!statsOutput.success()) {
                        return Result.error(statsOutput.error());
                    }

                    // Дополнительная статистика по результатам тестов (если есть)
                    Map<String, Object> testResultsStats = calculateTestResultsStats(context);

                    return buildResult(context, statsOutput, testResultsStats);
                });
    }

    private Mono<Result> calculateFromRuns(Context context, StatisticsCalculatorTool statsTool) {
        // Симулируем расчёт на основе данных о прогонах
        List<Map<String, Object>> runs = context.testRuns();

        // Рассчитываем базовую статистику из прогонов
        int totalTests = runs.stream()
                .mapToInt(r -> (Integer) r.getOrDefault("totalTests", 0))
                .sum();

        int passedTests = runs.stream()
                .mapToInt(r -> (Integer) r.getOrDefault("passedTests", 0))
                .sum();

        int failedTests = runs.stream()
                .mapToInt(r -> (Integer) r.getOrDefault("failedTests", 0))
                .sum();

        int skippedTests = runs.stream()
                .mapToInt(r -> (Integer) r.getOrDefault("skippedTests", 0))
                .sum();

        long totalDuration = runs.stream()
                .mapToLong(r -> ((Number) r.getOrDefault("durationMs", 0L)).longValue())
                .sum();

        double passRate = totalTests > 0 ? (double) passedTests / (passedTests + failedTests + skippedTests) * 100 : 0;

        Map<String, Object> runStats = new LinkedHashMap<>();
        runStats.put("totalRuns", runs.size());
        runStats.put("totalTests", totalTests);
        runStats.put("passedTests", passedTests);
        runStats.put("failedTests", failedTests);
        runStats.put("skippedTests", skippedTests);
        runStats.put("passRate", passRate);
        runStats.put("totalDurationMs", totalDuration);

        // Тренды по прогонам
        runStats.put("passRateTrend", calculatePassRateTrend(runs));
        runStats.put("trendDirection", calculateTrendDirection(runs));

        return Mono.just(buildRunBasedResult(context, runStats));
    }

    private Map<String, Object> calculateTestResultsStats(Context context) {
        Map<String, Object> stats = new LinkedHashMap<>();

        if (context.testResults() != null) {
            Map<String, Object> results = context.testResults();
            int passed = (Integer) results.getOrDefault("passedTests", 0);
            int failed = (Integer) results.getOrDefault("failedTests", 0);
            int skipped = (Integer) results.getOrDefault("skippedTests", 0);
            int total = passed + failed + skipped;

            stats.put("passedTests", passed);
            stats.put("failedTests", failed);
            stats.put("skippedTests", skipped);
            stats.put("totalTests", total);

            if (total > 0) {
                stats.put("passRate", (double) passed / total * 100);
                stats.put("failRate", (double) failed / total * 100);
                stats.put("skipRate", (double) skipped / total * 100);
            }
        }

        return stats;
    }

    private List<Map<String, Object>> calculatePassRateTrend(List<Map<String, Object>> runs) {
        List<Map<String, Object>> trend = new ArrayList<>();

        for (Map<String, Object> run : runs) {
            int total = (Integer) run.getOrDefault("totalTests", 0);
            int passed = (Integer) run.getOrDefault("passedTests", 0);

            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", run.get("executedAt"));
            point.put("value", total > 0 ? (double) passed / total * 100 : 0);
            trend.add(point);
        }

        return trend;
    }

    private String calculateTrendDirection(List<Map<String, Object>> runs) {
        if (runs.size() < 2) return "STABLE";

        // Простой анализ тренда: сравниваем первую и вторую половины
        int half = runs.size() / 2;

        double firstHalfAvg = runs.subList(0, half).stream()
                .mapToDouble(r -> {
                    int total = (Integer) r.getOrDefault("totalTests", 0);
                    int passed = (Integer) r.getOrDefault("passedTests", 0);
                    return total > 0 ? (double) passed / total * 100 : 0;
                })
                .average()
                .orElse(0);

        double secondHalfAvg = runs.subList(half, runs.size()).stream()
                .mapToDouble(r -> {
                    int total = (Integer) r.getOrDefault("totalTests", 0);
                    int passed = (Integer) r.getOrDefault("passedTests", 0);
                    return total > 0 ? (double) passed / total * 100 : 0;
                })
                .average()
                .orElse(0);

        if (secondHalfAvg > firstHalfAvg + 5) return "IMPROVING";
        if (secondHalfAvg < firstHalfAvg - 5) return "DECLINING";
        return "STABLE";
    }

    private Result buildResult(
            Context context,
            StatisticsCalculatorTool.Output statsOutput,
            Map<String, Object> testResultsStats) {

        Map<String, Object> statistics = new LinkedHashMap<>();

        // Базовая статистика из StatisticsCalculatorTool
        statistics.putAll(statsOutput.toMap());

        // Добавляем статистику по результатам тестов
        if (!testResultsStats.isEmpty()) {
            statistics.put("testResults", testResultsStats);
        }

        // Добавляем мета-информацию
        statistics.put("calculatedAt", java.time.OffsetDateTime.now().toString());
        statistics.put("dataSource", context.dataSource() != null ? context.dataSource() : "testCases");

        return new Result(
                true,
                null,
                statistics,
                statsOutput.totalTestCases(),
                statsOutput.activeTestCases(),
                statsOutput.draftTestCases(),
                statsOutput.archivedTestCases(),
                statsOutput.highAndCriticalCount(),
                statsOutput.automationPercentage(),
                statsOutput.hasNegativeTests(),
                statsOutput.hasSecurityTests()
        );
    }

    private Result buildRunBasedResult(Context context, Map<String, Object> runStats) {
        Map<String, Object> statistics = new LinkedHashMap<>(runStats);

        statistics.put("calculatedAt", java.time.OffsetDateTime.now().toString());
        statistics.put("dataSource", "testRuns");

        int total = (Integer) runStats.getOrDefault("totalTests", 0);
        int passed = (Integer) runStats.getOrDefault("passedTests", 0);
        int failed = (Integer) runStats.getOrDefault("failedTests", 0);

        return new Result(
                true,
                null,
                statistics,
                total,
                0, // active - not applicable for runs
                0, // draft - not applicable for runs
                0, // archived - not applicable for runs
                0, // high priority count - not applicable for runs
                0, // automation percentage - not available
                false, // has negative tests - not known
                false // has security tests - not known
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для расчёта статистики.
     */
    public record Context(
            List<TestCase> testCases,
            List<Map<String, Object>> testRuns,
            Map<String, Object> testResults,
            String dataSource,
            boolean includeProjectBreakdown
    ) {
        /**
         * Создаёт контекст из списка тест-кейсов.
         */
        public static Context fromTestCases(List<TestCase> testCases) {
            return new Context(testCases, null, null, "testCases", true);
        }

        /**
         * Создаёт контекст из списка тест-кейсов без разбивки по проектам.
         */
        public static Context fromTestCasesMinimal(List<TestCase> testCases) {
            return new Context(testCases, null, null, "testCases", false);
        }

        /**
         * Создаёт контекст из данных о прогонах.
         */
        public static Context fromTestRuns(List<Map<String, Object>> testRuns) {
            return new Context(null, testRuns, null, "testRuns", false);
        }

        /**
         * Создаёт контекст из результатов тестов.
         */
        public static Context fromTestResults(Map<String, Object> testResults) {
            return new Context(null, null, testResults, "testResults", false);
        }
    }

    /**
     * Результат расчёта статистики.
     */
    public record Result(
            boolean success,
            String error,
            Map<String, Object> statistics,
            int totalTestCases,
            long activeTestCases,
            long draftTestCases,
            long archivedTestCases,
            long highPriorityCount,
            double automationPercentage,
            boolean hasNegativeTests,
            boolean hasSecurityTests
    ) {
        public static Result error(String error) {
            return new Result(false, error, Map.of(), 0, 0, 0, 0, 0, 0, false, false);
        }

        /**
         * Возвращает процент активных тестов.
         */
        public double activePercentage() {
            return totalTestCases > 0 ? (double) activeTestCases / totalTestCases * 100 : 0;
        }

        /**
         * Возвращает процент draft тестов.
         */
        public double draftPercentage() {
            return totalTestCases > 0 ? (double) draftTestCases / totalTestCases * 100 : 0;
        }

        /**
         * Проверяет, достаточно ли негативных тестов.
         */
        public boolean hasAdequateNegativeCoverage() {
            return totalTestCases > 0 && hasNegativeTests;
        }

        /**
         * Проверяет, есть ли тесты безопасности.
         */
        public boolean hasSecurityCoverage() {
            return hasSecurityTests;
        }

        /**
         * Проверяет, достаточно ли автоматизировано.
         */
        public boolean isAdequatelyAutomated() {
            return automationPercentage >= 50;
        }

        /**
         * Возвращает статистику в виде Map для сериализации.
         */
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("success", success);
            if (error != null) map.put("error", error);
            if (statistics != null) map.put("statistics", statistics);
            map.put("totalTestCases", totalTestCases);
            map.put("activeTestCases", activeTestCases);
            map.put("draftTestCases", draftTestCases);
            map.put("archivedTestCases", archivedTestCases);
            map.put("highPriorityCount", highPriorityCount);
            map.put("automationPercentage", automationPercentage);
            map.put("hasNegativeTests", hasNegativeTests);
            map.put("hasSecurityTests", hasSecurityTests);
            return map;
        }
    }
}
