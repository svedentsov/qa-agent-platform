package com.example.ragollama.testcases.application.service;

import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import com.example.ragollama.testcases.domain.repository.TestRunRepository;
import com.example.ragollama.testcases.domain.repository.TestRunResultRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * Сервис для аналитики тест-кейсов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseAnalyticsService {

    private final TestCaseRepository testCaseRepository;
    private final TestRunRepository runRepository;
    private final TestRunResultRepository resultRepository;

    // ==================== Project Analytics ====================

    public Mono<ProjectAnalytics> getProjectAnalytics(UUID projectId) {
        return Mono.zip(
                testCaseRepository.countByProjectId(projectId),
                runRepository.countByProjectId(projectId),
                runRepository.calculateAveragePassRate(projectId).defaultIfEmpty(0.0)
        ).map(tuple -> {
            ProjectAnalytics analytics = new ProjectAnalytics();
            analytics.setTotalTestCases(tuple.getT1());
            analytics.setTotalRuns(tuple.getT2());
            analytics.setAveragePassRate(tuple.getT3());
            return analytics;
        });
    }

    public Mono<TrendAnalysis> getPassRateTrend(UUID projectId, int days) {
        OffsetDateTime from = OffsetDateTime.now().minusDays(days);
        // В реальной реализации здесь будет запрос к БД
        return Mono.just(new TrendAnalysis("PASS_RATE", days, new ArrayList<>()));
    }

    // ==================== Test Case Analytics ====================

    public Mono<TestCaseStatistics> getTestCaseStatistics(UUID testCaseId) {
        return resultRepository.countByTestCaseId(testCaseId)
                .flatMap(totalRuns -> {
                    if (totalRuns == 0) {
                        return Mono.just(new TestCaseStatistics(0, 0, 0, 0, 0.0, null));
                    }
                    return Mono.zip(
                            resultRepository.countByTestCaseId(testCaseId),
                            resultRepository.countExecutedByTestRunId(testCaseId).defaultIfEmpty(0L)
                    ).map(tuple -> {
                        long total = tuple.getT1();
                        long executed = tuple.getT2();
                        double passRate = executed > 0 ? (executed * 100.0 / total) : 0.0;
                        return new TestCaseStatistics(total, executed, 0, 0, passRate, null);
                    });
                });
    }

    public Flux<TestRunResultRepository.StatusCount> getExecutionHistory(UUID testCaseId, int limit) {
        // Возвращает историю выполнения тест-кейса
        return resultRepository.findRecentResultsForTestCase(null, testCaseId, limit)
                .map(result -> {
                    // Адаптируем для StatusCount
                    return new TestRunResultRepository.StatusCount() {
                        @Override
                        public String getStatus() {
                            return result.getStatus().name();
                        }
                        @Override
                        public Long getCount() {
                            return 1L;
                        }
                    };
                });
    }

    // ==================== Coverage Analytics ====================

    public Mono<CoverageReport> getCoverageReport(UUID projectId) {
        return Mono.zip(
                testCaseRepository.countByProjectId(projectId),
                testCaseRepository.countAutomatedByProjectId(projectId).defaultIfEmpty(0L)
        ).map(tuple -> {
            long total = tuple.getT1();
            long automated = tuple.getT2();
            CoverageReport report = new CoverageReport();
            report.setTotalTestCases(total);
            report.setAutomatedTestCases(automated);
            report.setManualTestCases(total - automated);
            report.setAutomationRate(total > 0 ? (automated * 100.0 / total) : 0.0);
            return report;
        });
    }

    // ==================== Quality Metrics ====================

    public Mono<QualityMetrics> getQualityMetrics(UUID projectId) {
        return Mono.zip(
                getProjectAnalytics(projectId),
                getCoverageReport(projectId)
        ).map(tuple -> {
            QualityMetrics metrics = new QualityMetrics();
            metrics.setProjectAnalytics(tuple.getT1());
            metrics.setCoverageReport(tuple.getT2());
            return metrics;
        });
    }

    // ==================== Dashboard ====================

    public Mono<DashboardData> getDashboardData(UUID projectId) {
        return Mono.zip(
                getProjectAnalytics(projectId),
                getCoverageReport(projectId),
                runRepository.findRecentByProjectId(projectId, 5).collectList()
        ).map(tuple -> {
            DashboardData dashboard = new DashboardData();
            dashboard.setAnalytics(tuple.getT1());
            dashboard.setCoverage(tuple.getT2());
            dashboard.setRecentRuns(tuple.getT3());
            return dashboard;
        });
    }

    // ==================== DTOs ====================

    @lombok.Data
    public static class ProjectAnalytics {
        private long totalTestCases;
        private long totalRuns;
        private double averagePassRate;
        private Map<String, Long> byType;
        private Map<String, Long> byPriority;
        private Map<String, Long> byStatus;
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    @lombok.NoArgsConstructor
    public static class TestCaseStatistics {
        private long totalExecutions;
        private long passedCount;
        private long failedCount;
        private long defectCount;
        private double passRate;
        private String lastExecutionStatus;
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    public static class TrendAnalysis {
        private String metric;
        private int periodDays;
        private List<DataPoint> dataPoints;
    }

    @lombok.Data
    @lombok.AllArgsConstructor
    @lombok.NoArgsConstructor
    public static class DataPoint {
        private OffsetDateTime date;
        private double value;
    }

    @lombok.Data
    public static class CoverageReport {
        private long totalTestCases;
        private long automatedTestCases;
        private long manualTestCases;
        private double automationRate;
        private Map<String, Double> byComponent;
    }

    @lombok.Data
    public static class QualityMetrics {
        private ProjectAnalytics projectAnalytics;
        private CoverageReport coverageReport;
        private double healthScore;
    }

    @lombok.Data
    public static class DashboardData {
        private ProjectAnalytics analytics;
        private CoverageReport coverage;
        private List<?> recentRuns;
    }
}