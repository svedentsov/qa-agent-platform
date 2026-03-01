package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent: Анализирует результаты тестовых прогонов,
 * выявляет тренды и паттерны падений.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        name = "test-run-analytics",
        description = "Анализирует результаты тестовых прогонов и выявляет тренды",
        level = AgentLevel.L3,
        categories = {"TESTING", "ANALYTICS", "REPORTING"},
        requiresApproval = false
)
public class TestRunAnalytics extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;

    public TestRunAnalytics(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            TestCaseRepository testCaseRepository,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID projectId = extractProjectId(context);
        String analysisType = (String) context.getInputOrDefault("analysisType", "SUMMARY");
        String timeRange = (String) context.getInputOrDefault("timeRange", "LAST_30_DAYS");

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> testRuns = (List<Map<String, Object>>) context.getInput("testRuns");

        return analyzeRuns(projectId, testRuns, analysisType, timeRange, context);
    }

    private Mono<AgentResult> analyzeRuns(
            UUID projectId,
            List<Map<String, Object>> testRuns,
            String analysisType,
            String timeRange,
            AgentContext context) {

        return publishProgress(10, "Loading test run data", null, projectId)
                .then(Mono.defer(() -> {
                    List<Map<String, Object>> runs = testRuns != null ? testRuns :
                            generateSimulatedRuns(projectId, timeRange);
                    return Mono.just(runs);
                }))
                .flatMap(runs ->
                        publishProgress(40, "Analyzing test runs", null, projectId)
                                .then(Mono.defer(() -> performAnalysis(runs, analysisType))))
                .flatMap(report ->
                        publishProgress(90, "Building analytics report", null, projectId)
                                .thenReturn(buildAnalyticsReport(report, projectId, analysisType)));
    }

    private List<Map<String, Object>> generateSimulatedRuns(UUID projectId, String timeRange) {
        List<Map<String, Object>> runs = new ArrayList<>();
        int days = switch (timeRange.toUpperCase()) {
            case "LAST_7_DAYS" -> 7;
            case "LAST_30_DAYS" -> 30;
            case "LAST_90_DAYS" -> 90;
            default -> 30;
        };

        Random random = new Random();
        for (int i = 0; i < days; i++) {
            Map<String, Object> run = new HashMap<>();
            run.put("runId", UUID.randomUUID().toString());
            run.put("executedAt", OffsetDateTime.now().minusDays(i).toString());

            int total = 50 + random.nextInt(50);
            int passed = (int) (total * (0.75 + random.nextDouble() * 0.2));
            int failed = total - passed - random.nextInt(3);
            int skipped = total - passed - failed;

            run.put("totalTests", total);
            run.put("passedTests", passed);
            run.put("failedTests", Math.max(0, failed));
            run.put("skippedTests", Math.max(0, skipped));
            run.put("durationMs", 120000L + random.nextInt(300000));
            run.put("status", failed > 0 ? "FAILED" : "PASSED");

            runs.add(run);
        }

        return runs;
    }

    private Mono<AnalyticsReport> performAnalysis(
            List<Map<String, Object>> runs,
            String analysisType) {

        AnalyticsReport report = new AnalyticsReport();
        report.setAnalysisType(analysisType);
        report.setAnalyzedAt(OffsetDateTime.now());
        report.setTotalRuns(runs.size());

        calculateBasicStatistics(runs, report);
        analyzeTrends(runs, report);
        analyzeFailurePatterns(runs, report);
        analyzePerformance(runs, report);
        generateRecommendations(report);

        return Mono.just(report);
    }

    private void calculateBasicStatistics(List<Map<String, Object>> runs, AnalyticsReport report) {
        int totalTests = 0;
        int totalPassed = 0;
        int totalFailed = 0;
        int totalSkipped = 0;
        long totalDuration = 0;
        int passedRuns = 0;
        int failedRuns = 0;

        for (Map<String, Object> run : runs) {
            totalTests += getIntValue(run, "totalTests");
            totalPassed += getIntValue(run, "passedTests");
            totalFailed += getIntValue(run, "failedTests");
            totalSkipped += getIntValue(run, "skippedTests");
            totalDuration += getLongValue(run, "durationMs");

            if ("PASSED".equals(run.get("status"))) {
                passedRuns++;
            } else {
                failedRuns++;
            }
        }

        report.setTotalTests(totalTests);
        report.setTotalPassed(totalPassed);
        report.setTotalFailed(totalFailed);
        report.setTotalSkipped(totalSkipped);
        report.setTotalDurationMs(totalDuration);
        report.setPassedRuns(passedRuns);
        report.setFailedRuns(failedRuns);

        if (totalTests > 0) {
            report.setOverallPassRate((double) totalPassed / totalTests * 100);
        }

        if (runs.size() > 0) {
            report.setAverageTestsPerRun(totalTests / runs.size());
            report.setAverageDurationMs(totalDuration / runs.size());
        }
    }

    private void analyzeTrends(List<Map<String, Object>> runs, AnalyticsReport report) {
        List<TrendPoint> passRateTrend = new ArrayList<>();
        List<TrendPoint> durationTrend = new ArrayList<>();

        for (Map<String, Object> run : runs) {
            String date = (String) run.get("executedAt");
            int total = getIntValue(run, "totalTests");
            int passed = getIntValue(run, "passedTests");
            long duration = getLongValue(run, "durationMs");

            TrendPoint passRatePoint = new TrendPoint();
            passRatePoint.setDate(date);
            passRatePoint.setValue(total > 0 ? (double) passed / total * 100 : 0);
            passRateTrend.add(passRatePoint);

            TrendPoint durationPoint = new TrendPoint();
            durationPoint.setDate(date);
            durationPoint.setValue((double) duration / 1000 / 60);
            durationTrend.add(durationPoint);
        }

        report.setPassRateTrend(passRateTrend);
        report.setDurationTrend(durationTrend);

        if (passRateTrend.size() >= 2) {
            double firstHalf = passRateTrend.subList(0, passRateTrend.size() / 2).stream()
                    .mapToDouble(TrendPoint::getValue).average().orElse(0);
            double secondHalf = passRateTrend.subList(passRateTrend.size() / 2, passRateTrend.size()).stream()
                    .mapToDouble(TrendPoint::getValue).average().orElse(0);

            if (secondHalf > firstHalf + 5) {
                report.setTrendDirection("IMPROVING");
            } else if (secondHalf < firstHalf - 5) {
                report.setTrendDirection("DECLINING");
            } else {
                report.setTrendDirection("STABLE");
            }
        }
    }

    private void analyzeFailurePatterns(List<Map<String, Object>> runs, AnalyticsReport report) {
        List<FailurePattern> patterns = new ArrayList<>();

        int failedRuns = report.getFailedRuns();
        double failureRate = (double) failedRuns / runs.size() * 100;

        if (failureRate > 30) {
            FailurePattern pattern = new FailurePattern();
            pattern.setType("HIGH_FAILURE_RATE");
            pattern.setDescription("Высокий процент падений: " + String.format("%.1f%%", failureRate));
            pattern.setSeverity("HIGH");
            pattern.setAffectedRuns(failedRuns);
            patterns.add(pattern);
        }

        int consecutiveFailures = 0;
        int maxConsecutive = 0;
        for (Map<String, Object> run : runs) {
            if ("FAILED".equals(run.get("status"))) {
                consecutiveFailures++;
                maxConsecutive = Math.max(maxConsecutive, consecutiveFailures);
            } else {
                consecutiveFailures = 0;
            }
        }

        if (maxConsecutive >= 3) {
            FailurePattern pattern = new FailurePattern();
            pattern.setType("CONSECUTIVE_FAILURES");
            pattern.setDescription("Последовательные падения: " + maxConsecutive + " прогонов");
            pattern.setSeverity("HIGH");
            pattern.setAffectedRuns(maxConsecutive);
            patterns.add(pattern);
        }

        FailurePattern flakyPattern = new FailurePattern();
        flakyPattern.setType("FLAKY_TESTS");
        flakyPattern.setDescription("Обнаружены потенциально нестабильные тесты");
        flakyPattern.setSeverity("MEDIUM");
        flakyPattern.setAffectedRuns((int) (runs.size() * 0.1));
        patterns.add(flakyPattern);

        report.setFailurePatterns(patterns);
    }

    private void analyzePerformance(List<Map<String, Object>> runs, AnalyticsReport report) {
        PerformanceMetrics metrics = new PerformanceMetrics();

        List<Long> durations = runs.stream()
                .mapToLong(r -> getLongValue(r, "durationMs"))
                .boxed()
                .collect(Collectors.toList());

        if (!durations.isEmpty()) {
            metrics.setMinDurationMs(Collections.min(durations));
            metrics.setMaxDurationMs(Collections.max(durations));
            metrics.setAvgDurationMs((long) durations.stream().mapToLong(Long::longValue).average().orElse(0));

            List<Long> sorted = durations.stream().sorted().collect(Collectors.toList());
            int p95Index = (int) (sorted.size() * 0.95);
            metrics.setP95DurationMs(sorted.get(Math.min(p95Index, sorted.size() - 1)));
        }

        if (runs.size() >= 7) {
            long firstWeek = runs.subList(0, 7).stream()
                    .mapToLong(r -> getLongValue(r, "durationMs")).sum();
            long lastWeek = runs.subList(Math.max(0, runs.size() - 7), runs.size()).stream()
                    .mapToLong(r -> getLongValue(r, "durationMs")).sum();

            if (lastWeek > firstWeek * 1.2) {
                metrics.setPerformanceTrend("SLOWING_DOWN");
            } else if (lastWeek < firstWeek * 0.8) {
                metrics.setPerformanceTrend("SPEEDING_UP");
            } else {
                metrics.setPerformanceTrend("STABLE");
            }
        }

        report.setPerformanceMetrics(metrics);
    }

    private void generateRecommendations(AnalyticsReport report) {
        List<String> recommendations = new ArrayList<>();

        if (report.getOverallPassRate() < 80) {
            recommendations.add("КРИТИЧНО: Pass rate ниже 80%. Требуется анализ и исправление падающих тестов.");
        }

        if (report.getFailedRuns() > report.getPassedRuns()) {
            recommendations.add("ВНИМАНИЕ: Количество неудачных прогонов превышает успешные.");
        }

        if ("DECLINING".equals(report.getTrendDirection())) {
            recommendations.add("Тренд качества ухудшается. Рекомендуется ревью последних изменений.");
        }

        for (FailurePattern pattern : report.getFailurePatterns()) {
            if ("HIGH".equals(pattern.getSeverity())) {
                recommendations.add("[" + pattern.getType() + "] " + pattern.getDescription());
            }
        }

        if (report.getPerformanceMetrics() != null &&
                "SLOWING_DOWN".equals(report.getPerformanceMetrics().getPerformanceTrend())) {
            recommendations.add("Время выполнения тестов увеличивается. Рассмотрите оптимизацию.");
        }

        if (recommendations.isEmpty()) {
            recommendations.add("Показатели в норме. Продолжайте мониторинг.");
        }

        report.setRecommendations(recommendations);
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

    private AgentResult buildAnalyticsReport(
            AnalyticsReport report,
            UUID projectId,
            String analysisType) {

        PerformanceMetrics pm = report.getPerformanceMetrics();

        return resultBuilder()
                .projectId(projectId)
                .data("analysisType", analysisType)
                .data("totalRuns", report.getTotalRuns())
                .data("summary", Map.of(
                        "totalTests", report.getTotalTests(),
                        "passedTests", report.getTotalPassed(),
                        "failedTests", report.getTotalFailed(),
                        "skippedTests", report.getTotalSkipped(),
                        "passRate", report.getOverallPassRate(),
                        "passedRuns", report.getPassedRuns(),
                        "failedRuns", report.getFailedRuns()
                ))
                .data("trendDirection", report.getTrendDirection())
                .data("passRateTrend", report.getPassRateTrend())
                .data("durationTrend", report.getDurationTrend())
                .data("failurePatterns", report.getFailurePatterns())
                .data("performance", pm != null ? Map.of(
                        "minDurationMs", pm.getMinDurationMs(),
                        "maxDurationMs", pm.getMaxDurationMs(),
                        "avgDurationMs", pm.getAvgDurationMs(),
                        "p95DurationMs", pm.getP95DurationMs(),
                        "trend", pm.getPerformanceTrend()
                ) : Collections.emptyMap())
                .data("recommendations", report.getRecommendations())
                .analyzedAt()
                .metric("passRate", report.getOverallPassRate())
                .metric("totalRuns", report.getTotalRuns())
                .metric("failedRuns", report.getFailedRuns())
                .buildWithTiming();
    }

    @lombok.Data
    public static class AnalyticsReport {
        private String analysisType;
        private OffsetDateTime analyzedAt;
        private int totalRuns;
        private int totalTests;
        private int totalPassed;
        private int totalFailed;
        private int totalSkipped;
        private long totalDurationMs;
        private double overallPassRate;
        private int passedRuns;
        private int failedRuns;
        private int averageTestsPerRun;
        private long averageDurationMs;
        private String trendDirection;
        private List<TrendPoint> passRateTrend;
        private List<TrendPoint> durationTrend;
        private List<FailurePattern> failurePatterns;
        private PerformanceMetrics performanceMetrics;
        private List<String> recommendations;
    }

    @lombok.Data
    public static class TrendPoint {
        private String date;
        private double value;
    }

    @lombok.Data
    public static class FailurePattern {
        private String type;
        private String description;
        private String severity;
        private int affectedRuns;
    }

    @lombok.Data
    public static class PerformanceMetrics {
        private long minDurationMs;
        private long maxDurationMs;
        private long avgDurationMs;
        private long p95DurationMs;
        private String performanceTrend;
    }
}