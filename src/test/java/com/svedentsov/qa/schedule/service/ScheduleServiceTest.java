package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.RescheduleJobRequest;
import com.svedentsov.qa.schedule.dto.ScheduleBindingPreview;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduleReferenceResolution;
import com.svedentsov.qa.schedule.dto.ScheduledRunPreview;
import com.svedentsov.qa.schedule.dto.UpdateScheduledJobRequest;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryState;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.JobExecutionAttemptRepository;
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
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleServiceTest {

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    @Mock
    private JobExecutionRepository jobExecutionRepository;

    @Mock
    private JobExecutionAttemptRepository attemptRepository;

    @Mock
    private JobExecutor jobExecutor;

    @Mock
    private ScheduleValidationService validationService;

    @Mock
    private ScheduleCalculationService calculationService;

    @Mock
    private ScheduleReferenceResolver referenceResolver;

    private ScheduleService service;
    private final Clock clock = Clock.fixed(Instant.parse("2026-05-06T00:00:00Z"), ZoneOffset.UTC);

    @BeforeEach
    void setUp() {
        service = new ScheduleService(
                scheduledJobRepository,
                jobExecutionRepository,
                attemptRepository,
                jobExecutor,
                validationService,
                calculationService,
                referenceResolver,
                new ScheduleFailureSignatureService(),
                clock
        );
    }

    @Test
    void shouldSaveNextExecutionAtWhenCreatingJob() {
        Instant nextRun = Instant.parse("2026-05-06T23:00:00Z");
        CreateScheduledJobRequest request = requestWithRetryPolicy();
        UUID projectId = UUID.randomUUID();
        when(validationService.validateAndPreview(request, 5)).thenReturn(preview(nextRun));
        when(referenceResolver.resolve(request)).thenReturn(Mono.just(new ScheduleReferenceResolution(
                new ScheduleBindingPreview(projectId, "Default Project", "sync-pipeline", "Sync Pipeline"),
                List.of()
        )));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.createJob(request))
                .assertNext(job -> {
                    assertEquals("Europe/Moscow", job.getTimeZone());
                    assertEquals(nextRun, job.getNextExecutionAt());
                    assertEquals(JobStatus.PENDING, job.getStatus());
                    assertEquals(projectId, job.getProjectId());
                    assertEquals("sync-pipeline", job.getPipelineName());
                    assertEquals(RetryStrategy.CUSTOM, job.getRetryStrategy());
                    assertEquals(10_000L, job.getRetryInitialDelayMs());
                    assertEquals(1.5D, job.getRetryMultiplier());
                    assertEquals(120_000L, job.getRetryMaxDelayMs());
                    assertEquals("10000,30000,120000", job.getRetryDelaySequence());
                })
                .verifyComplete();
    }

    @Test
    void shouldCreateAndRunJob() {
        Instant nextRun = Instant.parse("2026-05-06T23:00:00Z");
        CreateScheduledJobRequest request = request();
        JobExecution execution = new JobExecution();
        execution.setId(20L);
        execution.setScheduledJobId(10L);
        execution.setStatus(JobStatus.COMPLETED);
        execution.setStartedAt(Instant.parse("2026-05-06T00:00:00Z"));
        execution.setFinishedAt(Instant.parse("2026-05-06T00:00:01Z"));

        when(validationService.validateAndPreview(request, 5)).thenReturn(preview(nextRun));
        when(referenceResolver.resolve(request)).thenReturn(Mono.just(new ScheduleReferenceResolution(
                ScheduleBindingPreview.empty(),
                List.of()
        )));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> {
            ScheduledJob job = invocation.getArgument(0);
            job.setId(10L);
            return Mono.just(job);
        });
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(true, "ok", null, 10L)));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.just(execution));

        StepVerifier.create(service.createAndRunJob(request))
                .assertNext(result -> {
                    assertEquals(10L, result.job().getId());
                    assertEquals(20L, result.execution().getId());
                })
                .verifyComplete();
    }

    @Test
    void shouldReturnFailedExecutionWhenCreateAndRunHandlerFails() {
        Instant nextRun = Instant.parse("2026-05-06T23:00:00Z");
        CreateScheduledJobRequest request = request();
        JobExecution execution = new JobExecution();
        execution.setId(21L);
        execution.setScheduledJobId(10L);
        execution.setStatus(JobStatus.FAILED);
        execution.setStartedAt(Instant.parse("2026-05-06T00:00:00Z"));
        execution.setFinishedAt(Instant.parse("2026-05-06T00:00:01Z"));
        execution.setErrorMessage("boom");

        when(validationService.validateAndPreview(request, 5)).thenReturn(preview(nextRun));
        when(referenceResolver.resolve(request)).thenReturn(Mono.just(new ScheduleReferenceResolution(
                ScheduleBindingPreview.empty(),
                List.of()
        )));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> {
            ScheduledJob job = invocation.getArgument(0);
            job.setId(10L);
            return Mono.just(job);
        });
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(false, "boom", null, 10L)));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.just(execution));

        StepVerifier.create(service.createAndRunJob(request))
                .assertNext(result -> {
                    assertEquals(JobStatus.FAILED, result.job().getStatus());
                    assertEquals(JobStatus.FAILED, result.execution().getStatus());
                    assertEquals("boom", result.execution().getErrorMessage());
                })
                .verifyComplete();
    }

    @Test
    void shouldPersistCostFromHandlerResultTelemetry() {
        ScheduledJob job = existingJob(10L, 0L);
        AtomicReference<JobExecution> savedExecution = new AtomicReference<>();

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> {
            JobExecution execution = invocation.getArgument(0);
            if (execution.getId() == null) {
                execution.setId(40L);
            }
            savedExecution.set(execution);
            return Mono.just(execution);
        });
        when(attemptRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(
                true,
                "ok",
                Map.of("usage", Map.of("total_cost_usd", 0.0412)),
                10L
        )));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.defer(() -> Flux.just(savedExecution.get())));

        StepVerifier.create(service.triggerJob(10L))
                .assertNext(execution -> assertEquals(0.0412, execution.getCost()))
                .verifyComplete();
    }

    @Test
    void shouldPersistCostFromJsonResultTelemetry() {
        ScheduledJob job = existingJob(10L, 0L);
        AtomicReference<JobExecution> savedExecution = new AtomicReference<>();

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> {
            JobExecution execution = invocation.getArgument(0);
            if (execution.getId() == null) {
                execution.setId(41L);
            }
            savedExecution.set(execution);
            return Mono.just(execution);
        });
        when(attemptRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(
                true,
                "ok",
                "{\"usage\":{\"total_cost_usd\":0.0735}}",
                10L
        )));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.defer(() -> Flux.just(savedExecution.get())));

        StepVerifier.create(service.triggerJob(10L))
                .assertNext(execution -> assertEquals(0.0735, execution.getCost()))
                .verifyComplete();
    }

    @Test
    void shouldIgnoreMalformedCostTelemetry() {
        ScheduledJob job = existingJob(10L, 0L);
        AtomicReference<JobExecution> savedExecution = new AtomicReference<>();

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> {
            JobExecution execution = invocation.getArgument(0);
            if (execution.getId() == null) {
                execution.setId(42L);
            }
            savedExecution.set(execution);
            return Mono.just(execution);
        });
        when(attemptRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(
                true,
                "ok",
                "{\"usage\":{\"total_cost_usd\":\"not-a-number\"}}",
                10L
        )));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.defer(() -> Flux.just(savedExecution.get())));

        StepVerifier.create(service.triggerJob(10L))
                .assertNext(execution -> assertNull(execution.getCost()))
                .verifyComplete();
    }

    @Test
    void shouldIgnoreNullCostTelemetry() {
        ScheduledJob job = existingJob(10L, 0L);
        AtomicReference<JobExecution> savedExecution = new AtomicReference<>();

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> {
            JobExecution execution = invocation.getArgument(0);
            if (execution.getId() == null) {
                execution.setId(43L);
            }
            savedExecution.set(execution);
            return Mono.just(execution);
        });
        when(attemptRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(
                true,
                "ok",
                null,
                10L
        )));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.defer(() -> Flux.just(savedExecution.get())));

        StepVerifier.create(service.triggerJob(10L))
                .assertNext(execution -> assertNull(execution.getCost()))
                .verifyComplete();
    }

    @Test
    void shouldPersistFailureMetadataAndQueueRetryWhenExecutionFails() {
        ScheduledJob job = existingJob(10L, 2L);
        AtomicReference<JobExecution> savedExecution = new AtomicReference<>();
        List<JobExecution> savedExecutions = new ArrayList<>();
        RuntimeException timeout = new RuntimeException("ETIMEOUT 10.20.30.40:443");

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> {
            JobExecution execution = invocation.getArgument(0);
            if (execution.getId() == null) {
                execution.setId(30L);
            }
            savedExecution.set(execution);
            savedExecutions.add(execution);
            return Mono.just(execution);
        });
        when(attemptRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(
                false,
                "TimeoutError: ETIMEOUT connect 10.20.30.40:443",
                timeout,
                30_000L,
                1L,
                true,
                "TIMEOUT"
        )));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.defer(() -> Flux.just(savedExecution.get())));

        StepVerifier.create(service.triggerJob(10L))
                .assertNext(execution -> {
                    assertEquals(JobStatus.FAILED, execution.getStatus());
                    assertEquals(RetryState.QUEUED, execution.getRetryState());
                    assertEquals(Instant.parse("2026-05-06T00:00:30Z"), execution.getNextRetryAt());
                    assertEquals("TIMEOUT", execution.getFailureType());
                    assertTrue(execution.getTimedOut());
                    assertNotNull(execution.getStackTrace());
                    assertNotNull(execution.getFailureSignature());
                    assertTrue(execution.getFailureClusterId().startsWith("cluster-"));
                    assertEquals("sync-team", execution.getOwnerTeam());
                })
                .verifyComplete();

        assertTrue(savedExecutions.stream().anyMatch(execution -> RetryState.QUEUED.equals(execution.getRetryState())));
    }

    @Test
    void shouldMarkExecutionWarningWhenHandlerReturnsWarnings() {
        ScheduledJob job = existingJob(10L, 2L);
        AtomicReference<JobExecution> savedExecution = new AtomicReference<>();

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> {
            JobExecution execution = invocation.getArgument(0);
            if (execution.getId() == null) {
                execution.setId(31L);
            }
            savedExecution.set(execution);
            return Mono.just(execution);
        });
        when(attemptRepository.save(any())).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(any(ScheduledJob.class))).thenReturn(Mono.just(new JobExecutionResult(
                true,
                "partial",
                null,
                11L,
                1L,
                false,
                null,
                List.of("Некоторые данные отсутствуют")
        )));
        when(jobExecutionRepository.findAllByScheduledJobId(10L)).thenReturn(Flux.defer(() -> Flux.just(savedExecution.get())));

        StepVerifier.create(service.triggerJob(10L))
                .assertNext(execution -> {
                    assertEquals(JobStatus.WARNING, execution.getStatus());
                    assertEquals(RetryState.NONE, execution.getRetryState());
                    assertNull(execution.getNextRetryAt());
                    assertTrue(execution.getResultData().contains("Некоторые данные отсутствуют"));
                    assertEquals(JobStatus.WARNING, job.getStatus());
                })
                .verifyComplete();
    }

    @Test
    void shouldMarkExecutionExhaustedWhenRetryLimitIsReached() {
        ScheduledJob job = existingJob(10L, 1L);
        JobExecution execution = new JobExecution();
        execution.setId(20L);
        execution.setScheduledJobId(10L);
        execution.setStatus(JobStatus.FAILED);
        execution.setRetryAttempts(2L);
        execution.setRetryState(RetryState.QUEUED);
        execution.setNextRetryAt(clock.instant());

        when(jobExecutionRepository.findById(20L)).thenReturn(Mono.just(execution));
        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.retryExecutionNow(20L))
                .assertNext(result -> {
                    assertEquals(JobStatus.FAILED, result.getStatus());
                    assertEquals(RetryState.EXHAUSTED, result.getRetryState());
                    assertNull(result.getNextRetryAt());
                    assertEquals(clock.instant(), result.getRetryExhaustedAt());
                })
                .verifyComplete();

        verify(jobExecutor, never()).executeJob(any(ScheduledJob.class));
    }

    @Test
    void shouldReturnValidationErrorWhenCreateAndRunRequestIsInvalid() {
        CreateScheduledJobRequest request = request();
        SchedulePreviewResponse invalidPreview = new SchedulePreviewResponse(
                false,
                "Europe/Moscow",
                List.of(),
                List.of(),
                List.of(),
                null,
                null
        );
        when(validationService.validateAndPreview(request, 5)).thenReturn(invalidPreview);
        when(referenceResolver.resolve(request)).thenReturn(Mono.just(new ScheduleReferenceResolution(
                ScheduleBindingPreview.empty(),
                List.of()
        )));

        StepVerifier.create(service.createAndRunJob(request))
                .expectErrorMatches(error -> error instanceof com.svedentsov.qa.schedule.model.ScheduleValidationException)
                .verify();
    }

    @Test
    void shouldUpdateJobAndRecalculateNextExecution() {
        ScheduledJob job = existingJob(10L, 2L);
        Instant nextRun = Instant.parse("2026-05-07T00:00:00Z");
        UpdateScheduledJobRequest update = new UpdateScheduledJobRequest(
                "Updated sync",
                "Updated description",
                JobTriggerType.CRON,
                "0 3 * * *",
                null,
                null,
                "Europe/Moscow",
                "com.example.UpdatedHandler",
                "{\"ownerTeam\":\"updated\"}",
                null,
                null,
                null,
                null,
                null,
                4L,
                600_000L,
                true,
                null,
                null,
                null,
                null,
                null,
                "qa-platform",
                null,
                RetryStrategy.FIXED,
                5_000L,
                1.0D,
                60_000L,
                null
        );

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(validationService.validateAndPreview(any(CreateScheduledJobRequest.class), anyInt())).thenReturn(preview(nextRun));
        when(referenceResolver.resolve(any(CreateScheduledJobRequest.class))).thenReturn(Mono.just(new ScheduleReferenceResolution(
                ScheduleBindingPreview.empty(),
                List.of()
        )));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.updateJob(10L, update))
                .assertNext(updated -> {
                    assertEquals("Updated sync", updated.getName());
                    assertEquals("0 3 * * *", updated.getCronExpression());
                    assertEquals("com.example.UpdatedHandler", updated.getHandlerClass());
                    assertEquals(nextRun, updated.getNextExecutionAt());
                    assertEquals(600_000L, updated.getTimeoutMs());
                    assertEquals(RetryStrategy.FIXED, updated.getRetryStrategy());
                    assertEquals(clock.instant(), updated.getUpdatedAt());
                })
                .verifyComplete();
    }

    @Test
    void shouldRescheduleJobToInterval() {
        ScheduledJob job = existingJob(10L, 2L);
        Instant nextRun = Instant.parse("2026-05-06T00:15:00Z");
        RescheduleJobRequest request = new RescheduleJobRequest(
                JobTriggerType.INTERVAL,
                null,
                900_000L,
                null,
                "Europe/Moscow",
                true
        );

        when(scheduledJobRepository.findById(10L)).thenReturn(Mono.just(job));
        when(validationService.validateAndPreview(any(CreateScheduledJobRequest.class), anyInt())).thenReturn(preview(nextRun));
        when(referenceResolver.resolve(any(CreateScheduledJobRequest.class))).thenReturn(Mono.just(new ScheduleReferenceResolution(
                ScheduleBindingPreview.empty(),
                List.of()
        )));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.rescheduleJob(10L, request))
                .assertNext(updated -> {
                    assertEquals(JobTriggerType.INTERVAL, updated.getTriggerType());
                    assertNull(updated.getCronExpression());
                    assertEquals(900_000L, updated.getIntervalMs());
                    assertEquals(nextRun, updated.getNextExecutionAt());
                    assertTrue(updated.isEnabled());
                })
                .verifyComplete();

        verify(calculationService, never()).parseExecuteAt(any(), any(ZoneId.class));
    }

    @Test
    void shouldRecalculateNextExecutionAfterScheduledCronRun() {
        ScheduledJob job = new ScheduledJob();
        job.setId(10L);
        job.setName("Sync");
        job.setTriggerType(JobTriggerType.CRON);
        job.setCronExpression("0 2 * * *");
        job.setTimeZone("Europe/Moscow");
        job.setHandlerClass(ScheduleValidationServiceTest.TestRunnableHandler.class.getName());
        job.setEnabled(true);
        job.setStatus(JobStatus.PENDING);
        job.setNextExecutionAt(Instant.parse("2026-04-29T10:00:00Z"));

        Instant recalculated = Instant.parse("2026-04-29T10:01:00Z");
        when(scheduledJobRepository.findAllDueJobs()).thenReturn(Flux.just(job));
        when(jobExecutionRepository.save(any(JobExecution.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));
        when(jobExecutor.executeJob(job)).thenReturn(Mono.just(new JobExecutionResult(true, "ok", null, 10L)));
        when(calculationService.nextExecutionAfter(any(ScheduledJob.class), any(Instant.class))).thenReturn(recalculated);
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.executeDueJobs())
                .assertNext(saved -> {
                    assertEquals(JobStatus.COMPLETED, saved.getStatus());
                    assertEquals(recalculated, saved.getNextExecutionAt());
                    assertNotNull(saved.getLastExecutionAt());
                })
                .verifyComplete();
    }

    private CreateScheduledJobRequest request() {
        return new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                ScheduleValidationServiceTest.TestRunnableHandler.class.getName(),
                "{}",
                3L,
                300_000L,
                true
        );
    }

    private CreateScheduledJobRequest requestWithRetryPolicy() {
        return new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                ScheduleValidationServiceTest.TestRunnableHandler.class.getName(),
                "{}",
                3L,
                300_000L,
                true,
                null,
                null,
                RetryStrategy.CUSTOM,
                10_000L,
                1.5D,
                120_000L,
                "10000,30000,120000"
        );
    }

    private SchedulePreviewResponse preview(Instant nextRun) {
        return new SchedulePreviewResponse(
                true,
                "Europe/Moscow",
                List.of(),
                List.of(),
                List.of(new ScheduledRunPreview(1, nextRun, "2026-04-30T02:00")),
                null,
                null
        );
    }

    private ScheduledJob existingJob(Long id, Long maxRetries) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        job.setName("sync-accounts-job");
        job.setDescription("Sync accounts");
        job.setTriggerType(JobTriggerType.CRON);
        job.setCronExpression("0 2 * * *");
        job.setTimeZone("Europe/Moscow");
        job.setHandlerClass("com.example.SyncAccountsHandler");
        job.setParameters("{\"ownerTeam\":\"sync-team\"}");
        job.setPipelineName("sync-team");
        job.setMaxRetries(maxRetries);
        job.setTimeoutMs(30_000L);
        job.setStatus(JobStatus.PENDING);
        job.setEnabled(true);
        return job;
    }
}
