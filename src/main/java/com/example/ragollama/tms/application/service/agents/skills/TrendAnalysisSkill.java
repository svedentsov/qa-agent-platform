package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для анализа трендов в тестовых данных.
 * <p>
 * Аналитический скилл, который:
 * - Принимает исторические данные тестовых прогонов
 * - Выявляет тренды: улучшение/ухудшение стабильности
 * - Находит паттерны падений и аномалии
 * - Анализирует производительность тестов
 * <p>
 * Переиспользуется в:
 * - TestRunAnalytics
 */
@Slf4j
@Component
public class TrendAnalysisSkill implements AgentSkill<TrendAnalysisSkill.Context, TrendAnalysisSkill.Result> {

    public static final String NAME = "trend-analysis";

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует тренды в тестовых данных: улучшение/ухудшение, паттерны, аномалии";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of();
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        if (context.testRuns() == null || context.testRuns().isEmpty()) {
            return Mono.just(Result.error("No test runs provided for trend analysis"));
        }

        return analyzeTrends(context);
    }

    private Mono<Result> analyzeTrends(Context context) {
        List<Map<String, Object>> runs = context.testRuns();
        Map<String, Object> analysis = new LinkedHashMap<>();

        // Базовая статистика по прогонам
        Map<String, Object> basicStats = calculateBasicStatistics(runs);
        analysis.put("basicStatistics", basicStats);

        // Анализ тренда pass rate
        Map<String, Object> passRateTrend = analyzePassRateTrend(runs);
        analysis.put("passRateTrend", passRateTrend);

        // Анализ тренда длительности
        Map<String, Object> durationTrend = analyzeDurationTrend(runs);
        analysis.put("durationTrend", durationTrend);

        // Выявление паттернов падений
        List<Map<String, Object>> failurePatterns = analyzeFailurePatterns(runs);
        analysis.put("failurePatterns", failurePatterns);

        // Выявление аномалий
        List<Map<String, Object>> anomalies = detectAnomalies(runs);
        analysis.put("anomalies", anomalies);

        // Определение общего направления тренда
        String overallTrend = determineOverallTrend(passRateTrend, durationTrend, failurePatterns, anomalies);
        analysis.put("trendDirection", overallTrend);

        // Генерация рекомендаций
        List<String> recommendations = generateRecommendations(analysis);
        analysis.put("recommendations", recommendations);

        // Мета-информация
        analysis.put("analyzedAt", java.time.OffsetDateTime.now().toString());
        analysis.put("totalRuns", runs.size());
        analysis.put("timeRange", context.timeRange() != null ? context.timeRange() : "CUSTOM");

        return Mono.just(new Result(
                true,
                null,
                analysis,
                overallTrend,
                (double) passRateTrend.getOrDefault("currentValue", 0.0),
                (int) basicStats.getOrDefault("failedRuns", 0),
                (int) basicStats.getOrDefault("passedRuns", 0),
                failurePatterns.size(),
                anomalies.size(),
                recommendations
        ));
    }

    private Map<String, Object> calculateBasicStatistics(List<Map<String, Object>> runs) {
        Map<String, Object> stats = new LinkedHashMap<>();

        int totalTests = 0;
        int totalPassed = 0;
        int totalFailed = 0;
        int totalSkipped = 0;
        long totalDuration = 0;
        int passedRuns = 0;
        int failedRuns = 0;

        for (Map<String, Object> run : runs) {
            int total = getIntValue(run, "totalTests");
            int passed = getIntValue(run, "passedTests");
            int failed = getIntValue(run, "failedTests");
            int skipped = getIntValue(run, "skippedTests");
            long duration = getLongValue(run, "durationMs");

            totalTests += total;
            totalPassed += passed;
            totalFailed += failed;
            totalSkipped += skipped;
            totalDuration += duration;

            if ("PASSED".equals(run.get("status")) || failed == 0) {
                passedRuns++;
            } else {
                failedRuns++;
            }
        }

        stats.put("totalRuns", runs.size());
        stats.put("totalTests", totalTests);
        stats.put("passedTests", totalPassed);
        stats.put("failedTests", totalFailed);
        stats.put("skippedTests", totalSkipped);
        stats.put("passedRuns", passedRuns);
        stats.put("failedRuns", failedRuns);
        stats.put("totalDurationMs", totalDuration);

        if (totalTests > 0) {
            stats.put("overallPassRate", (double) totalPassed / totalTests * 100);
            stats.put("overallFailRate", (double) totalFailed / totalTests * 100);
        }

        if (runs.size() > 0) {
            stats.put("avgTestsPerRun", totalTests / runs.size());
            stats.put("avgDurationMs", totalDuration / runs.size());
        }

        return stats;
    }

    private Map<String, Object> analyzePassRateTrend(List<Map<String, Object>> runs) {
        Map<String, Object> trend = new LinkedHashMap<>();
        List<Map<String, Object>> points = new ArrayList<>();

        double sumPassRate = 0;
        double minPassRate = 100;
        double maxPassRate = 0;

        for (Map<String, Object> run : runs) {
            int total = getIntValue(run, "totalTests");
            int passed = getIntValue(run, "passedTests");

            double passRate = total > 0 ? (double) passed / total * 100 : 0;
            sumPassRate += passRate;
            minPassRate = Math.min(minPassRate, passRate);
            maxPassRate = Math.max(maxPassRate, passRate);

            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", run.get("executedAt"));
            point.put("value", passRate);
            point.put("runId", run.get("runId"));
            points.add(point);
        }

        trend.put("dataPoints", points);
        trend.put("averageValue", runs.size() > 0 ? sumPassRate / runs.size() : 0);
        trend.put("minValue", minPassRate);
        trend.put("maxValue", maxPassRate);

        // Определяем направление тренда
        if (points.size() >= 2) {
            int half = points.size() / 2;
            double firstHalfAvg = points.subList(0, half).stream()
                    .mapToDouble(p -> (double) p.get("value"))
                    .average().orElse(0);
            double secondHalfAvg = points.subList(half, points.size()).stream()
                    .mapToDouble(p -> (double) p.get("value"))
                    .average().orElse(0);

            String direction;
            if (secondHalfAvg > firstHalfAvg + 5) {
                direction = "IMPROVING";
            } else if (secondHalfAvg < firstHalfAvg - 5) {
                direction = "DECLINING";
            } else {
                direction = "STABLE";
            }

            trend.put("direction", direction);
            trend.put("currentValue", points.get(points.size() - 1).get("value"));
            trend.put("change", secondHalfAvg - firstHalfAvg);
        } else {
            trend.put("direction", "INSUFFICIENT_DATA");
            trend.put("currentValue", points.isEmpty() ? 0 : points.get(0).get("value"));
        }

        return trend;
    }

    private Map<String, Object> analyzeDurationTrend(List<Map<String, Object>> runs) {
        Map<String, Object> trend = new LinkedHashMap<>();
        List<Map<String, Object>> points = new ArrayList<>();

        long sumDuration = 0;
        long minDuration = Long.MAX_VALUE;
        long maxDuration = 0;

        for (Map<String, Object> run : runs) {
            long duration = getLongValue(run, "durationMs");
            sumDuration += duration;
            minDuration = Math.min(minDuration, duration);
            maxDuration = Math.max(maxDuration, duration);

            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", run.get("executedAt"));
            point.put("value", duration / 1000.0 / 60.0); // в минутах
            point.put("runId", run.get("runId"));
            points.add(point);
        }

        trend.put("dataPoints", points);
        trend.put("averageValue", runs.size() > 0 ? (double) sumDuration / runs.size() / 1000 / 60 : 0);
        trend.put("minValue", minDuration == Long.MAX_VALUE ? 0 : minDuration / 1000.0 / 60.0);
        trend.put("maxValue", maxDuration / 1000.0 / 60.0);

        // Определяем направление тренда
        if (points.size() >= 2) {
            int half = points.size() / 2;
            double firstHalfAvg = points.subList(0, half).stream()
                    .mapToDouble(p -> (double) p.get("value"))
                    .average().orElse(0);
            double secondHalfAvg = points.subList(half, points.size()).stream()
                    .mapToDouble(p -> (double) p.get("value"))
                    .average().orElse(0);

            String direction;
            if (secondHalfAvg > firstHalfAvg * 1.2) {
                direction = "SLOWING_DOWN";
            } else if (secondHalfAvg < firstHalfAvg * 0.8) {
                direction = "SPEEDING_UP";
            } else {
                direction = "STABLE";
            }

            trend.put("direction", direction);
            trend.put("currentValue", points.get(points.size() - 1).get("value"));
            trend.put("changePercent", firstHalfAvg > 0 ? (secondHalfAvg - firstHalfAvg) / firstHalfAvg * 100 : 0);
        } else {
            trend.put("direction", "INSUFFICIENT_DATA");
            trend.put("currentValue", points.isEmpty() ? 0 : points.get(0).get("value"));
        }

        return trend;
    }

    private List<Map<String, Object>> analyzeFailurePatterns(List<Map<String, Object>> runs) {
        List<Map<String, Object>> patterns = new ArrayList<>();

        // Паттерн 1: Высокий процент падений
        long failedRunsCount = runs.stream()
                .filter(r -> !"PASSED".equals(r.get("status")) && getIntValue(r, "failedTests") > 0)
                .count();

        double failureRate = (double) failedRunsCount / runs.size() * 100;
        if (failureRate > 30) {
            Map<String, Object> pattern = new LinkedHashMap<>();
            pattern.put("type", "HIGH_FAILURE_RATE");
            pattern.put("description", "Высокий процент падений: " + String.format("%.1f%%", failureRate));
            pattern.put("severity", "HIGH");
            pattern.put("affectedRuns", failedRunsCount);
            pattern.put("recommendation", "Требуется анализ корневых причин падений");
            patterns.add(pattern);
        }

        // Паттерн 2: Последовательные падения
        int consecutiveFailures = 0;
        int maxConsecutive = 0;
        for (Map<String, Object> run : runs) {
            if (!"PASSED".equals(run.get("status")) && getIntValue(run, "failedTests") > 0) {
                consecutiveFailures++;
                maxConsecutive = Math.max(maxConsecutive, consecutiveFailures);
            } else {
                consecutiveFailures = 0;
            }
        }

        if (maxConsecutive >= 3) {
            Map<String, Object> pattern = new LinkedHashMap<>();
            pattern.put("type", "CONSECUTIVE_FAILURES");
            pattern.put("description", "Обнаружено до " + maxConsecutive + " последовательных падений");
            pattern.put("severity", "HIGH");
            pattern.put("affectedRuns", maxConsecutive);
            pattern.put("recommendation", "Проверить регрессионные изменения");
            patterns.add(pattern);
        }

        // Паттерн 3: Нестабильные тесты (flaky)
        List<Map<String, Object>> runStatuses = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            runStatuses.add(Map.of(
                    "status", run.get("status"),
                    "failedTests", getIntValue(run, "failedTests")
            ));
        }

        // Простейшая эвристика для flaky: чередование pass/fail
        int alternations = 0;
        String prevStatus = null;
        for (Map<String, Object> status : runStatuses) {
            String currentStatus = (String) status.get("status");
            if (prevStatus != null && !prevStatus.equals(currentStatus)) {
                alternations++;
            }
            prevStatus = currentStatus;
        }

        double alternationRate = (double) alternations / Math.max(1, runs.size() - 1) * 100;
        if (alternationRate > 40) {
            Map<String, Object> pattern = new LinkedHashMap<>();
            pattern.put("type", "POTENTIALLY_FLAKY");
            pattern.put("description", "Обнаружена высокая вариативность результатов");
            pattern.put("severity", "MEDIUM");
            pattern.put("alternationRate", alternationRate);
            pattern.put("recommendation", "Проверить нестабильные тесты");
            patterns.add(pattern);
        }

        // Паттерн 4: Рост количества тестов
        if (runs.size() >= 7) {
            int firstWeekTotal = runs.subList(0, Math.min(7, runs.size())).stream()
                    .mapToInt(r -> getIntValue(r, "totalTests"))
                    .sum();
            int lastWeekTotal = runs.subList(Math.max(0, runs.size() - 7), runs.size()).stream()
                    .mapToInt(r -> getIntValue(r, "totalTests"))
                    .sum();

            if (lastWeekTotal > firstWeekTotal * 1.5) {
                Map<String, Object> pattern = new LinkedHashMap<>();
                pattern.put("type", "RAPID_TEST_GROWTH");
                pattern.put("description", "Быстрый рост количества тестов");
                pattern.put("severity", "LOW");
                pattern.put("firstWeekCount", firstWeekTotal);
                pattern.put("lastWeekCount", lastWeekTotal);
                pattern.put("recommendation", "Рассмотреть оптимизацию тестового набора");
                patterns.add(pattern);
            }
        }

        return patterns;
    }

    private List<Map<String, Object>> detectAnomalies(List<Map<String, Object>> runs) {
        List<Map<String, Object>> anomalies = new ArrayList<>();

        if (runs.size() < 5) {
            return anomalies;
        }

        // Вычисляем среднее и стандартное отклонение для pass rate
        List<Double> passRates = new ArrayList<>();
        for (Map<String, Object> run : runs) {
            int total = getIntValue(run, "totalTests");
            int passed = getIntValue(run, "passedTests");
            passRates.add(total > 0 ? (double) passed / total * 100 : 0);
        }

        double avgPassRate = passRates.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double stdDev = Math.sqrt(passRates.stream()
                .map(p -> Math.pow(p - avgPassRate, 2))
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0));

        // Находим аномалии (отклонение более чем на 2 стандартных отклонения)
        for (int i = 0; i < runs.size(); i++) {
            double passRate = passRates.get(i);
            if (Math.abs(passRate - avgPassRate) > 2 * stdDev) {
                Map<String, Object> anomaly = new LinkedHashMap<>();
                anomaly.put("type", "PASS_RATE_SPIKE");
                anomaly.put("date", runs.get(i).get("executedAt"));
                anomaly.put("runId", runs.get(i).get("runId"));
                anomaly.put("value", passRate);
                anomaly.put("deviation", passRate - avgPassRate);
                anomaly.put("severity", Math.abs(passRate - avgPassRate) > 3 * stdDev ? "HIGH" : "MEDIUM");
                anomalies.add(anomaly);
            }
        }

        // Аномалии по длительности
        List<Long> durations = runs.stream()
                .map(r -> getLongValue(r, "durationMs"))
                .toList();

        double avgDuration = durations.stream().mapToLong(Long::longValue).average().orElse(0.0);
        double durationStdDev = Math.sqrt(durations.stream()
                .map(d -> Math.pow(d - avgDuration, 2))
                .mapToDouble(Double::doubleValue)
                .average()
                .orElse(0));

        for (int i = 0; i < runs.size(); i++) {
            long duration = durations.get(i);
            if (Math.abs(duration - avgDuration) > 2 * durationStdDev) {
                Map<String, Object> anomaly = new LinkedHashMap<>();
                anomaly.put("type", "DURATION_SPIKE");
                anomaly.put("date", runs.get(i).get("executedAt"));
                anomaly.put("runId", runs.get(i).get("runId"));
                anomaly.put("value", duration / 1000.0 / 60.0);
                anomaly.put("deviation", (duration - avgDuration) / 1000.0 / 60.0);
                anomaly.put("severity", Math.abs(duration - avgDuration) > 3 * durationStdDev ? "HIGH" : "MEDIUM");
                anomalies.add(anomaly);
            }
        }

        return anomalies;
    }

    private String determineOverallTrend(
            Map<String, Object> passRateTrend,
            Map<String, Object> durationTrend,
            List<Map<String, Object>> failurePatterns,
            List<Map<String, Object>> anomalies) {

        int positiveSignals = 0;
        int negativeSignals = 0;

        // Сигналы от pass rate тренда
        String prDirection = (String) passRateTrend.get("direction");
        if ("IMPROVING".equals(prDirection)) {
            positiveSignals++;
        } else if ("DECLINING".equals(prDirection)) {
            negativeSignals++;
        }

        // Сигналы от duration тренда
        String durDirection = (String) durationTrend.get("direction");
        if ("SPEEDING_UP".equals(durDirection)) {
            positiveSignals++;
        } else if ("SLOWING_DOWN".equals(durDirection)) {
            negativeSignals++;
        }

        // Сигналы от паттернов падений
        long highSeverityPatterns = failurePatterns.stream()
                .filter(p -> "HIGH".equals(p.get("severity")))
                .count();
        negativeSignals += highSeverityPatterns;

        // Сигналы от аномалий
        long highSeverityAnomalies = anomalies.stream()
                .filter(a -> "HIGH".equals(a.get("severity")))
                .count();
        negativeSignals += highSeverityAnomalies;

        // Определяем общий тренд
        if (negativeSignals >= 3) {
            return "CRITICAL";
        } else if (negativeSignals > positiveSignals) {
            return "DECLINING";
        } else if (positiveSignals > negativeSignals) {
            return "IMPROVING";
        } else {
            return "STABLE";
        }
    }

    private List<String> generateRecommendations(Map<String, Object> analysis) {
        List<String> recommendations = new ArrayList<>();

        String trendDirection = (String) analysis.get("trendDirection");

        if ("CRITICAL".equals(trendDirection)) {
            recommendations.add("КРИТИЧНО: Обнаружены серьёзные проблемы с качеством тестов. Немедленное исследование требуется.");
        }

        if ("DECLINING".equals(trendDirection)) {
            recommendations.add("Тренд качества ухудшается. Рекомендуется ревью последних изменений.");
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> failurePatterns = (List<Map<String, Object>>) analysis.get("failurePatterns");

        if (failurePatterns != null) {
            for (Map<String, Object> pattern : failurePatterns) {
                if ("HIGH".equals(pattern.get("severity"))) {
                    recommendations.add("[" + pattern.get("type") + "] " + pattern.get("recommendation"));
                }
            }
        }

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> anomalies = (List<Map<String, Object>>) analysis.get("anomalies");

        if (anomalies != null && !anomalies.isEmpty()) {
            long highSeverityAnomalies = anomalies.stream()
                    .filter(a -> "HIGH".equals(a.get("severity")))
                    .count();

            if (highSeverityAnomalies > 0) {
                recommendations.add("Обнаружено " + highSeverityAnomalies + " критических аномалий. Требуется анализ.");
            }
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> durationTrend = (Map<String, Object>) analysis.get("durationTrend");

        if (durationTrend != null && "SLOWING_DOWN".equals(durationTrend.get("direction"))) {
            recommendations.add("Время выполнения тестов увеличивается. Рассмотрите параллелизацию или оптимизацию.");
        }

        if (recommendations.isEmpty()) {
            if ("IMPROVING".equals(trendDirection)) {
                recommendations.add("Позитивный тренд. Продолжайте текущие практики.");
            } else {
                recommendations.add("Показатели стабильны. Продолжайте мониторинг.");
            }
        }

        return recommendations;
    }

    private int getIntValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        return 0;
    }

    private long getLongValue(Map<String, Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        return 0L;
    }

    // ==================== Context & Result ====================

    /**
     * Контекст для анализа трендов.
     */
    public record Context(
            List<Map<String, Object>> testRuns,
            String timeRange,
            boolean includeAnomalies,
            boolean includePatterns
    ) {
        /**
         * Создаёт контекст для анализа трендов из списка прогонов.
         */
        public static Context fromTestRuns(List<Map<String, Object>> testRuns) {
            return new Context(testRuns, "CUSTOM", true, true);
        }

        /**
         * Создаёт контекст с временным диапазоном.
         */
        public static Context fromTestRuns(List<Map<String, Object>> testRuns, String timeRange) {
            return new Context(testRuns, timeRange, true, true);
        }
    }

    /**
     * Результат анализа трендов.
     */
    public record Result(
            boolean success,
            String error,
            Map<String, Object> analysis,
            String trendDirection,
            double currentPassRate,
            int failedRuns,
            int passedRuns,
            int patternCount,
            int anomalyCount,
            List<String> recommendations
    ) {
        public static Result error(String error) {
            return new Result(false, error, Map.of(), "ERROR", 0, 0, 0, 0, 0, List.of());
        }

        /**
         * Проверяет, есть ли критические проблемы.
         */
        public boolean hasCriticalIssues() {
            return "CRITICAL".equals(trendDirection) || "DECLINING".equals(trendDirection);
        }

        /**
         * Проверяет, есть ли аномалии.
         */
        public boolean hasAnomalies() {
            return anomalyCount > 0;
        }

        /**
         * Возвращает анализ в виде Map для сериализации.
         */
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("success", success);
            if (error != null) map.put("error", error);
            if (analysis != null) map.put("analysis", analysis);
            map.put("trendDirection", trendDirection);
            map.put("currentPassRate", currentPassRate);
            map.put("failedRuns", failedRuns);
            map.put("passedRuns", passedRuns);
            map.put("patternCount", patternCount);
            map.put("anomalyCount", anomalyCount);
            map.put("recommendations", recommendations);
            return map;
        }
    }
}
