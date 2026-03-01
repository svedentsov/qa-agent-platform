package com.example.ragollama.tms.application.service;

import com.example.ragollama.tms.api.dto.AnalyticsDto.DashboardResponse;
import com.example.ragollama.tms.api.dto.AnalyticsDto.FlakyTestCase;
import com.example.ragollama.tms.api.dto.AnalyticsDto.ProjectAnalyticsResponse;
import com.example.ragollama.tms.api.dto.AnalyticsDto.RecentActivity;
import com.example.ragollama.tms.api.dto.AnalyticsDto.StaleTestCase;
import com.example.ragollama.tms.api.dto.AnalyticsDto.SummaryStats;
import com.example.ragollama.tms.api.dto.AnalyticsDto.TrendPoint;
import com.example.ragollama.tms.api.dto.AnalyticsDto.UpcomingSchedule;
import com.example.ragollama.tms.api.dto.AnalyticsDto.StatusDistribution;
import com.example.ragollama.tms.domain.entity.TestCaseProject;
import com.example.ragollama.tms.domain.model.TestCaseStatus;
import com.example.ragollama.tms.domain.repository.TestCaseExecutionMetricsRepository;
import com.example.ragollama.tms.domain.repository.TestCaseFavoriteRepository;
import com.example.ragollama.tms.domain.repository.TestCaseProjectRepository;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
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
                getSummaryStats(projectId),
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

    private Mono<SummaryStats> getSummaryStats(UUID projectId) {
        return Mono.zip(
                testCaseRepository.countByProjectId(projectId),
                favoriteRepository.findByUserId("system").count(),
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