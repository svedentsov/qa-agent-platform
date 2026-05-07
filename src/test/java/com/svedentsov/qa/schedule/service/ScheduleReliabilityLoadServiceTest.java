package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleReliabilityLoadDashboardResponse;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleReliabilityLoadServiceTest {

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    @Mock
    private JobExecutionRepository jobExecutionRepository;

    @Mock
    private ScheduleCalculationService calculationService;

    private ScheduleReliabilityLoadService service;

    @BeforeEach
    void setUp() {
        service = new ScheduleReliabilityLoadService(
                scheduledJobRepository,
                jobExecutionRepository,
                calculationService,
                Clock.fixed(Instant.parse("2026-05-07T00:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void shouldBuildDashboardFromExecutionHistory() {
        ScheduledJob job = job(10L, "billing.reconcile", "billing.Handler");
        JobExecution success = execution(10L, JobStatus.COMPLETED, "2026-05-06T01:00:00Z", 1_000L, 1L, false);
        JobExecution failure = execution(10L, JobStatus.FAILED, "2026-05-06T02:00:00Z", 2_000L, 3L, true);
        JobExecution baseline = execution(10L, JobStatus.COMPLETED, "2026-05-05T01:00:00Z", 500L, 1L, false);

        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(job));
        when(jobExecutionRepository.findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(any(), any()))
                .thenReturn(Flux.just(success, failure), Flux.just(baseline));
        when(jobExecutionRepository.findAllByStatus(JobStatus.RUNNING)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard("24h", null, null, 5))
                .assertNext(response -> {
                    assertEquals(Instant.parse("2026-05-06T00:00:00Z"), response.windowStart());
                    assertEquals(Instant.parse("2026-05-07T00:00:00Z"), response.windowEnd());
                    assertEquals(9, response.kpis().size());
                    assertKpi(response, "successRate", 50.0);
                    assertKpi(response, "failedRuns", 1.0);
                    assertFalse(response.retryDistribution().isEmpty());
                    assertTrue(response.retryDistribution().stream()
                            .anyMatch(bucket -> "3 попытки".equals(bucket.label()) && bucket.runs() == 1));
                    assertEquals(1, response.unstableSchedules().size());
                    assertEquals(50.0, response.unstableSchedules().get(0).reliability());
                    assertFalse(response.handlerBottlenecks().isEmpty());
                    assertFalse(response.recommendations().isEmpty());
                    assertTrue(response.recommendations().stream()
                            .anyMatch(recommendation -> "расписание".equals(recommendation.targetType())
                                    && "10".equals(recommendation.targetId())));
                    assertEquals(1, response.scheduleRows().size());
                })
                .verifyComplete();
    }

    @Test
    void shouldCountMissedRunsPerScheduleInsideSameBucket() {
        ScheduledJob completedJob = job(10L, "billing.reconcile", "billing.Handler",
                Instant.parse("2026-05-06T01:00:00Z"));
        ScheduledJob missedJob = job(11L, "analytics.aggregate", "analytics.Handler",
                Instant.parse("2026-05-06T01:05:00Z"));
        JobExecution completedExecution = execution(10L, JobStatus.COMPLETED, "2026-05-06T01:00:00Z", 1_000L, 1L, false);

        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(completedJob, missedJob));
        when(jobExecutionRepository.findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(any(), any()))
                .thenReturn(Flux.just(completedExecution), Flux.empty());
        when(jobExecutionRepository.findAllByStatus(JobStatus.RUNNING)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard("24h", null, null, 5))
                .assertNext(response -> {
                    assertKpi(response, "missedRuns", 1.0);
                    assertTrue(response.runsOverTime().stream().anyMatch(point -> point.missedRuns() == 1L));
                    assertTrue(response.scheduleRows().stream()
                            .anyMatch(row -> row.scheduledJobId().equals(11L)
                                    && row.failedRuns() == 1L
                                    && row.totalRuns() == 1L
                                    && row.reliability() == 0.0));
                })
                .verifyComplete();
    }

    @Test
    void shouldRejectInvalidWindow() {
        StepVerifier.create(service.getDashboard("abc", null, null, 5))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("window"))
                .verify();
    }

    private void assertKpi(ScheduleReliabilityLoadDashboardResponse response, String id, Double expected) {
        Double value = response.kpis().stream()
                .filter(kpi -> id.equals(kpi.id()))
                .findFirst()
                .map(ScheduleReliabilityLoadDashboardResponse.DashboardKpi::value)
                .orElse(null);
        assertNotNull(value);
        assertEquals(expected, value);
    }

    private ScheduledJob job(Long id, String name, String handlerClass) {
        return job(id, name, handlerClass, null);
    }

    private ScheduledJob job(Long id, String name, String handlerClass, Instant executeAt) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        job.setName(name);
        job.setTriggerType(JobTriggerType.ONE_TIME);
        job.setExecuteAt(executeAt);
        job.setHandlerClass(handlerClass);
        job.setCreatedAt(Instant.parse("2026-05-01T00:00:00Z"));
        job.setEnabled(true);
        return job;
    }

    private JobExecution execution(Long jobId,
                                   JobStatus status,
                                   String startedAt,
                                   Long durationMs,
                                   Long attempts,
                                   boolean timedOut) {
        JobExecution execution = new JobExecution();
        execution.setScheduledJobId(jobId);
        execution.setStatus(status);
        execution.setStartedAt(Instant.parse(startedAt));
        execution.setScheduledAt(Instant.parse(startedAt));
        execution.setFinishedAt(Instant.parse(startedAt).plusMillis(durationMs));
        execution.setDurationMs(durationMs);
        execution.setRetryAttempts(attempts);
        execution.setTimedOut(timedOut);
        execution.setFailureType(timedOut ? "TIMEOUT" : null);
        execution.setQueueDelayMs(1_000L);
        execution.setHandlerClass("billing.Handler");
        return execution;
    }
}
