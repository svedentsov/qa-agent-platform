package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.tms.api.dto.AnalyticsDto.*;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseFavoriteRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import com.svedentsov.qa.tms.domain.testrun.repository.TestCaseExecutionMetricsRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

/**
 * Сервис для аналитики тест-кейсов.
 */
@Slf4j
@Service("testCaseAnalyticsService")
@RequiredArgsConstructor
public class TestCaseAnalyticsService {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseProjectRepository projectRepository;
    private final TestCaseExecutionMetricsRepository metricsRepository;
    private final TestCaseFavoriteRepository favoriteRepository;

    public Mono<ProjectAnalyticsResponse> getProjectAnalytics(UUID projectId) {
        return Mono.zip(
                testCaseRepository.countByProjectId(projectId),
                testCaseRepository.countByProjectIdAndStatus(projectId, TestCaseStatus.ACTIVE),
                testCaseRepository.countByProjectIdAndStatus(projectId, TestCaseStatus.DRAFT),
                testCaseRepository.countByProjectIdAndStatus(projectId, TestCaseStatus.ARCHIVED),
                metricsRepository.getAveragePassRateByProjectId(projectId),
                metricsRepository.countFlakyTestCases(projectId, 0.3),
                projectRepository.findById(projectId)
        ).map(tuple -> {
            long total = tuple.getT1();
            long active = tuple.getT2();
            long draft = tuple.getT3();
            long archived = tuple.getT4();
            Double avgPassRate = tuple.getT5() != null ? tuple.getT5() * 100 : 0.0;
            long flakyCount = tuple.getT6();
            TestCaseProject project = tuple.getT7();

            return new ProjectAnalyticsResponse(
                    projectId,
                    project != null ? project.getName() : "Unknown",
                    (int) total,
                    (int) active,
                    (int) draft,
                    (int) archived,
                    0,
                    0,
                    0,
                    0,
                    0,
                    0,
                    avgPassRate,
                    null,
                    0.0,
                    (int) flakyCount,
                    0,
                    null,
                    List.of(new StatusDistribution("ACTIVE", (int) active),
                            new StatusDistribution("DRAFT", (int) draft),
                            new StatusDistribution("ARCHIVED", (int) archived)),
                    List.of(),
                    List.of()
            );
        });
    }

    public Mono<DashboardResponse> getDashboard(UUID projectId, String userId) {
        return Mono.zip(
                getSummaryStats(projectId, userId),
                getRecentActivities(projectId, 10).collectList(),
                getPassRateTrend(projectId, 30).collectList(),
                getFlakyTestCases(projectId, 0.3, 5).collectList(),
                getStaleTestCases(projectId, 30, 5).collectList(),
                getUpcomingSchedules(projectId, 5).collectList()
        ).map(tuple -> new DashboardResponse(
                tuple.getT1(),
                tuple.getT2(),
                tuple.getT3(),
                tuple.getT4(),
                tuple.getT5(),
                tuple.getT6()
        ));
    }

    private Mono<SummaryStats> getSummaryStats(UUID projectId, String userId) {
        return Mono.zip(
                testCaseRepository.countByProjectId(projectId),
                hasText(userId) ? favoriteRepository.findByUserId(userId.trim()).count() : Mono.just(0L),
                metricsRepository.getAveragePassRateByProjectId(projectId)
        ).map(tuple -> new SummaryStats(
                tuple.getT1().intValue(),
                0,
                0,
                0,
                tuple.getT3() != null ? tuple.getT3() * 100 : 0.0,
                0,
                0.0
        ));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private Flux<RecentActivity> getRecentActivities(UUID projectId, int limit) {
        return Flux.empty();
    }

    private Flux<TrendPoint> getPassRateTrend(UUID projectId, int days) {
        return Flux.empty();
    }

    private Flux<FlakyTestCase> getFlakyTestCases(UUID projectId, double threshold, int limit) {
        return metricsRepository.findFlakyTestCases(threshold, limit)
                .flatMap(metrics -> testCaseRepository.findById(metrics.getTestCaseId())
                        .map(tc -> new FlakyTestCase(
                                tc.getId(),
                                tc.getTitle(),
                                metrics.getFlakyScore(),
                                metrics.getTotalExecutions(),
                                metrics.getPassRate()
                        )));
    }

    private Flux<StaleTestCase> getStaleTestCases(UUID projectId, int daysSinceExecution, int limit) {
        return Flux.empty();
    }

    private Flux<UpcomingSchedule> getUpcomingSchedules(UUID projectId, int limit) {
        return Flux.empty();
    }
}
