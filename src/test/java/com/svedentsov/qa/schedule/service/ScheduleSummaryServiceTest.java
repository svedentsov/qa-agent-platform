package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import com.svedentsov.qa.schedule.repository.JobExecutionArtifactRepository;
import com.svedentsov.qa.schedule.repository.JobExecutionAttemptRepository;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleSummaryServiceTest {

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    @Mock
    private JobExecutionRepository jobExecutionRepository;

    @Mock
    private JobExecutionAttemptRepository attemptRepository;

    @Mock
    private JobExecutionArtifactRepository artifactRepository;

    @Mock
    private ScheduleExecutionLogService logService;

    @Mock
    private ScheduleAuditService auditService;

    private ScheduleSummaryService service;
    private final Clock clock = Clock.fixed(Instant.parse("2026-05-06T00:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        service = new ScheduleSummaryService(
                scheduledJobRepository,
                jobExecutionRepository,
                attemptRepository,
                artifactRepository,
                logService,
                auditService,
                new ScheduleRetryPolicyService(),
                new CronExpressionValidator(),
                clock
        );
    }

    @Test
    void shouldBuildSummaryWithLastExecutionAndRetryPolicy() {
        ScheduledJob job = job();
        JobExecution execution = execution(JobStatus.WARNING);
        execution.setEnvironment("prod");
        execution.setCodeVersion("1.14.3");
        execution.setGitSha("a1b2c3d");

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(jobExecutionRepository.findLatestByScheduledJobId(10L)).thenReturn(Mono.just(execution));
        when(artifactRepository.countByJobExecutionId(20L)).thenReturn(Mono.just(3L));

        StepVerifier.create(service.getSummary(10L))
                .assertNext(summary -> {
                    assertEquals("DailySalesReportJob", summary.job().name());
                    assertEquals(ScheduledExecutionMode.NO_AGENT, summary.job().executionMode());
                    assertEquals("com.company.NoAgentHandler", summary.job().deterministicHandlerClass());
                    assertEquals(JobStatus.WARNING, summary.lastExecution().status());
                    assertEquals(3L, summary.lastExecution().artifactCount());
                    assertEquals("prod", summary.lastExecution().environment());
                    assertEquals(RetryStrategy.FIXED, summary.retryPolicy().strategy());
                    assertEquals(List.of(10_000L, 10_000L), summary.retryPolicy().delaySequenceMs());
                    assertEquals(Instant.parse("2026-05-06T06:00:00Z"), summary.nextExecution().scheduledAt());
                    assertTrue(summary.actions().canRunNow());
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnSummaryWithoutLastExecution() {
        ScheduledJob job = job();
        job.setNextExecutionAt(null);

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(jobExecutionRepository.findLatestByScheduledJobId(10L)).thenReturn(Mono.empty());

        StepVerifier.create(service.getSummary(10L))
                .assertNext(summary -> {
                    assertNull(summary.lastExecution());
                    assertNull(summary.nextExecution());
                    assertEquals(3L, summary.retryPolicy().maxAttempts());
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnFilteredHistoryWithPageMetadata() {
        Instant from = Instant.parse("2026-05-01T00:00:00Z");
        Instant to = Instant.parse("2026-05-07T00:00:00Z");
        JobExecution execution = execution(JobStatus.WARNING);

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job()));
        when(jobExecutionRepository.findHistory(10L, from, to, "WARNING", 10, 0L)).thenReturn(Flux.just(execution));
        when(jobExecutionRepository.countHistory(10L, from, to, "WARNING")).thenReturn(Mono.just(1L));
        when(artifactRepository.countByJobExecutionId(20L)).thenReturn(Mono.just(2L));

        StepVerifier.create(service.getHistory(10L, from, to, "warning", 0, 10, "startedAt,desc"))
                .assertNext(history -> {
                    assertEquals(10L, history.scheduledJobId());
                    assertEquals("WARNING", history.status());
                    assertEquals(1L, history.page().total());
                    assertEquals(2L, history.items().getFirst().artifactCount());
                    assertEquals(JobStatus.WARNING, history.items().getFirst().status());
                })
                .verifyComplete();
    }

    @Test
    void shouldRejectUnsupportedHistoryStatus() {
        ScheduleSummaryService.SummaryRequestException exception = assertThrows(
                ScheduleSummaryService.SummaryRequestException.class,
                () -> service.getHistory(10L, null, null, "broken", 0, 10, "startedAt,desc")
        );

        assertEquals("Неподдерживаемый статус запуска: broken", exception.getMessage());
    }

    @Test
    void shouldBuildExecutionDetailWithFallbackAttempt() {
        ScheduledJob job = job();
        JobExecution execution = execution(JobStatus.COMPLETED);

        when(jobExecutionRepository.findById(20L)).thenReturn(Mono.just(execution));
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(attemptRepository.findAllByJobExecutionIdOrderByAttemptNumberAsc(20L)).thenReturn(Flux.empty());
        when(artifactRepository.findAllByJobExecutionIdOrderByCreatedAtAsc(20L)).thenReturn(Flux.empty());

        StepVerifier.create(service.getExecutionDetail(20L))
                .assertNext(detail -> {
                    assertEquals("DailySalesReportJob", detail.jobName());
                    assertEquals(JobStatus.COMPLETED, detail.status());
                    assertEquals(1, detail.attempts().size());
                    assertTrue(detail.attempts().getFirst().primaryAttempt());
                    assertEquals(JobStatus.COMPLETED, detail.attempts().getFirst().status());
                    assertTrue(detail.artifacts().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldCopyParametersAndRecordAudit() {
        ScheduledJob job = job();
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(auditService.record(10L, null, "copy_parameters", "API", "Параметры запланированной задачи скопированы", null))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.copyParameters(10L))
                .assertNext(response -> {
                    assertEquals(10L, response.scheduledJobId());
                    assertEquals("{\"department\":\"sales\"}", response.parameters());
                    assertEquals(clock.instant(), response.copiedAt());
                })
                .verifyComplete();

        verify(auditService).record(10L, null, "copy_parameters", "API", "Параметры запланированной задачи скопированы", null);
    }

    private ScheduledJob job() {
        ScheduledJob job = new ScheduledJob();
        job.setId(10L);
        job.setName("DailySalesReportJob");
        job.setDescription("Daily sales report");
        job.setTriggerType(JobTriggerType.CRON);
        job.setCronExpression("0 6 * * *");
        job.setTimeZone("UTC");
        job.setNextExecutionAt(Instant.parse("2026-05-06T06:00:00Z"));
        job.setHandlerClass("com.company.agents.jobs.sales.DailySalesReportJob");
        job.setParameters("{\"department\":\"sales\"}");
        job.setExecutionMode(ScheduledExecutionMode.NO_AGENT);
        job.setDeterministicHandlerClass("com.company.NoAgentHandler");
        job.setDeterministicParameters("{\"department\":\"sales\"}");
        job.setStatus(JobStatus.PENDING);
        job.setEnabled(true);
        job.setMaxRetries(2L);
        job.setRetryStrategy(RetryStrategy.FIXED);
        job.setRetryInitialDelayMs(10_000L);
        job.setRetryMaxDelayMs(60_000L);
        job.setTimeoutMs(600_000L);
        job.setCreatedAt(Instant.parse("2026-05-01T00:00:00Z"));
        job.setUpdatedAt(Instant.parse("2026-05-02T00:00:00Z"));
        return job;
    }

    private JobExecution execution(JobStatus status) {
        JobExecution execution = new JobExecution();
        execution.setId(20L);
        execution.setScheduledJobId(10L);
        execution.setStatus(status);
        execution.setScheduledAt(Instant.parse("2026-05-05T06:00:00Z"));
        execution.setStartedAt(Instant.parse("2026-05-05T06:00:02Z"));
        execution.setFinishedAt(Instant.parse("2026-05-05T06:00:12Z"));
        execution.setDurationMs(10_000L);
        execution.setQueueDelayMs(2_000L);
        execution.setRetryAttempts(1L);
        execution.setRetryState(RetryState.NONE);
        execution.setTriggerSource("SCHEDULED");
        execution.setResultData("{\"files\":3}");
        execution.setHandlerClass("com.company.agents.jobs.sales.DailySalesReportJob");
        execution.setTimedOut(false);
        return execution;
    }
}
