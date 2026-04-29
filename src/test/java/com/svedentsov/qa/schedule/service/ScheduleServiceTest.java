package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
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

import java.time.Instant;
import java.util.List;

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

    private ScheduleService service;

    @BeforeEach
    void setUp() {
        service = new ScheduleService(
                scheduledJobRepository,
                jobExecutionRepository,
                jobExecutor,
                validationService,
                calculationService
        );
    }

    @Test
    void shouldSaveNextExecutionAtWhenCreatingJob() {
        Instant nextRun = Instant.parse("2026-04-29T23:00:00Z");
        CreateScheduledJobRequest request = request();
        when(validationService.validateAndPreview(request, 5)).thenReturn(preview(nextRun));
        when(scheduledJobRepository.save(any(ScheduledJob.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        StepVerifier.create(service.createJob(request))
                .assertNext(job -> {
                    assertEquals("Europe/Moscow", job.getTimeZone());
                    assertEquals(nextRun, job.getNextExecutionAt());
                    assertEquals(JobStatus.PENDING, job.getStatus());
                })
                .verifyComplete();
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
