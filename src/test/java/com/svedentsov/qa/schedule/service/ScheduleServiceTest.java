package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.ScheduleBindingPreview;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduleReferenceResolution;
import com.svedentsov.qa.schedule.dto.ScheduledRunPreview;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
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
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleServiceTest {

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    @Mock
    private JobExecutionRepository jobExecutionRepository;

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
                jobExecutor,
                validationService,
                calculationService,
                referenceResolver,
                clock
        );
    }

    @Test
    void shouldSaveNextExecutionAtWhenCreatingJob() {
        Instant nextRun = Instant.parse("2026-05-06T23:00:00Z");
        CreateScheduledJobRequest request = request();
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
}
