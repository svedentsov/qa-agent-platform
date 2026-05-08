package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleFailureDashboardResponse;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.JobExecutionAttempt;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.repository.JobExecutionAttemptRepository;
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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleFailureDashboardServiceTest {

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    @Mock
    private JobExecutionRepository jobExecutionRepository;

    @Mock
    private JobExecutionAttemptRepository attemptRepository;

    @Mock
    private ScheduleService scheduleService;

    private ScheduleFailureDashboardService service;

    @BeforeEach
    void setUp() {
        service = new ScheduleFailureDashboardService(
                scheduledJobRepository,
                jobExecutionRepository,
                attemptRepository,
                new ScheduleFailureSignatureService(),
                scheduleService,
                Clock.fixed(Instant.parse("2026-05-07T00:00:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void shouldBuildFailureDashboardWithDetailAndRetryHistory() {
        ScheduledJob job = job();
        JobExecution failed = failedExecution(20L, "2026-05-06T12:00:00Z");
        JobExecution baseline = completedExecution(21L, "2026-05-05T12:00:00Z");
        JobExecution queued = failedExecution(22L, "2026-05-06T13:00:00Z");
        queued.setRetryState(RetryState.QUEUED);
        queued.setNextRetryAt(Instant.parse("2026-05-07T00:05:00Z"));
        JobExecution stuck = runningExecution(23L, "2026-05-06T01:00:00Z");

        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(job));
        when(jobExecutionRepository.findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(any(), any()))
                .thenReturn(Flux.just(failed), Flux.just(baseline));
        when(jobExecutionRepository.findAllByStatus(JobStatus.RUNNING)).thenReturn(Flux.just(stuck));
        when(jobExecutionRepository.findAllByRetryState(RetryState.QUEUED)).thenReturn(Flux.just(queued));
        when(attemptRepository.findAllByJobExecutionIdOrderByAttemptNumberAsc(20L))
                .thenReturn(Flux.just(attempt(1L, JobStatus.FAILED), attempt(2L, JobStatus.FAILED)));

        StepVerifier.create(service.getDashboard("24h", null, null, null, null, null, null, null, 25, 0))
                .assertNext(response -> {
                    assertEquals(Instant.parse("2026-05-06T00:00:00Z"), response.windowStart());
                    assertKpi(response, "failuresToday", 1.0);
                    assertKpi(response, "retryQueueSize", 1.0);
                    assertKpi(response, "timeouts", 1.0);
                    assertKpi(response, "stuckRunning", 1.0);
                    assertEquals(1, response.rows().size());
                    assertTrue(response.rows().get(0).retryExhausted());
                    assertEquals("billing-team", response.rows().get(0).ownerTeam());
                    assertNotNull(response.selectedFailure());
                    assertEquals(2, response.selectedFailure().retryHistory().size());
                    assertFalse(response.selectedFailure().availableActions().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnEmptyDashboardWhenNoFailures() {
        when(scheduledJobRepository.findAll()).thenReturn(Flux.empty());
        when(jobExecutionRepository.findAllByStartedAtGreaterThanEqualAndStartedAtLessThan(any(), any()))
                .thenReturn(Flux.empty(), Flux.empty());
        when(jobExecutionRepository.findAllByStatus(JobStatus.RUNNING)).thenReturn(Flux.empty());
        when(jobExecutionRepository.findAllByRetryState(RetryState.QUEUED)).thenReturn(Flux.empty());

        StepVerifier.create(service.getDashboard("24h", null, null, null, null, null, null, null, 25, 0))
                .assertNext(response -> {
                    assertTrue(response.rows().isEmpty());
                    assertEquals(0, response.page().totalRows());
                    assertEquals(null, response.selectedFailure());
                })
                .verifyComplete();
    }

    private void assertKpi(ScheduleFailureDashboardResponse response, String id, Double expected) {
        Double value = response.kpis().stream()
                .filter(kpi -> id.equals(kpi.id()))
                .findFirst()
                .map(ScheduleFailureDashboardResponse.FailureKpi::value)
                .orElseThrow();
        assertEquals(expected, value);
    }

    private ScheduledJob job() {
        ScheduledJob job = new ScheduledJob();
        job.setId(10L);
        job.setName("sync-accounts-job");
        job.setHandlerClass("billing.SyncAccountsHandler");
        job.setTriggerType(JobTriggerType.CRON);
        job.setCronExpression("0 * * * *");
        job.setMaxRetries(5L);
        job.setTimeoutMs(30_000L);
        job.setPipelineName("billing-team");
        job.setEnabled(true);
        return job;
    }

    private JobExecution failedExecution(Long id, String startedAt) {
        JobExecution execution = new JobExecution();
        execution.setId(id);
        execution.setScheduledJobId(10L);
        execution.setStatus(JobStatus.FAILED);
        execution.setStartedAt(Instant.parse(startedAt));
        execution.setFinishedAt(Instant.parse(startedAt).plusSeconds(30));
        execution.setDurationMs(30_000L);
        execution.setRetryAttempts(6L);
        execution.setRetryState(RetryState.EXHAUSTED);
        execution.setTimedOut(true);
        execution.setFailureType("TIMEOUT");
        execution.setErrorMessage("connect ETIMEDOUT 10.23.45.67:443");
        execution.setHandlerClass("billing.SyncAccountsHandler");
        execution.setOwnerTeam("billing-team");
        execution.setResultData("{\"service\":\"AccountsService\",\"endpoint\":\"https://accounts.internal/api/v1/summary\"}");
        return execution;
    }

    private JobExecution completedExecution(Long id, String startedAt) {
        JobExecution execution = failedExecution(id, startedAt);
        execution.setStatus(JobStatus.COMPLETED);
        execution.setTimedOut(false);
        execution.setFailureType(null);
        execution.setErrorMessage(null);
        return execution;
    }

    private JobExecution runningExecution(Long id, String startedAt) {
        JobExecution execution = new JobExecution();
        execution.setId(id);
        execution.setScheduledJobId(10L);
        execution.setStatus(JobStatus.RUNNING);
        execution.setStartedAt(Instant.parse(startedAt));
        execution.setHandlerClass("billing.SyncAccountsHandler");
        return execution;
    }

    private JobExecutionAttempt attempt(Long attemptNumber, JobStatus status) {
        JobExecutionAttempt attempt = new JobExecutionAttempt();
        attempt.setId(attemptNumber);
        attempt.setJobExecutionId(20L);
        attempt.setAttemptNumber(attemptNumber);
        attempt.setStatus(status);
        attempt.setStartedAt(Instant.parse("2026-05-06T12:00:00Z").plusSeconds(attemptNumber));
        attempt.setFinishedAt(Instant.parse("2026-05-06T12:00:10Z").plusSeconds(attemptNumber));
        attempt.setDurationMs(10_000L);
        attempt.setFailureType(status == JobStatus.FAILED ? "TIMEOUT" : null);
        attempt.setTimedOut(status == JobStatus.FAILED);
        return attempt;
    }
}
