package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.FieldValidationError;
import com.svedentsov.qa.schedule.dto.RescheduleJobRequest;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.dto.ScheduledJobHandlerDescriptor;
import com.svedentsov.qa.schedule.dto.UpdateScheduledJobRequest;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleValidationException;
import com.svedentsov.qa.schedule.service.ScheduleService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleControllerTest {

    private WebTestClient webTestClient;

    @Mock
    private ScheduleService scheduleService;

    @Mock
    private JobExecutor jobExecutor;

    @Mock
    private JobHandlerRegistry jobHandlerRegistry;

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToController(new ScheduleController(scheduleService, jobExecutor, jobHandlerRegistry)).build();
    }

    @Test
    void shouldReturnPreview() {
        CreateScheduledJobRequest request = request();
        when(scheduleService.validateJob(eq(request), eq(5))).thenReturn(Mono.just(validPreview()));

        webTestClient.post()
                .uri("/api/v1/schedule/preview")
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.valid").isEqualTo(true)
                .jsonPath("$.timeZone").isEqualTo("Europe/Moscow");
    }

    @Test
    void shouldReturnValidationBodyOnCreateFailure() {
        CreateScheduledJobRequest request = request();
        SchedulePreviewResponse response = invalidPreview();
        when(scheduleService.createJob(eq(request))).thenReturn(Mono.error(new ScheduleValidationException(response)));

        webTestClient.post()
                .uri("/api/v1/schedule")
                .bodyValue(request)
                .exchange()
                .expectStatus().isBadRequest()
                .expectBody()
                .jsonPath("$.valid").isEqualTo(false)
                .jsonPath("$.errors[0].field").isEqualTo("cronExpression");
    }

    @Test
    void shouldReturnHandlers() {
        when(jobHandlerRegistry.getHandlers()).thenReturn(List.of(new ScheduledJobHandlerDescriptor(
                "SyncHandler",
                "com.example.SyncHandler",
                "Sync Handler",
                "Runs sync",
                "sync",
                true,
                true,
                List.of()
        )));

        webTestClient.get()
                .uri("/api/v1/schedule/handlers")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].className").isEqualTo("com.example.SyncHandler");
    }

    @Test
    void shouldCreateAndRunJob() {
        CreateScheduledJobRequest request = request();
        ScheduledJob job = scheduledJob();
        JobExecution execution = execution();
        when(scheduleService.createAndRunJob(eq(request)))
                .thenReturn(Mono.just(new ScheduleService.ScheduledJobRunResult(job, execution)));

        webTestClient.post()
                .uri("/api/v1/schedule/create-and-run")
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.job.id").isEqualTo(10)
                .jsonPath("$.execution.id").isEqualTo(20)
                .jsonPath("$.execution.status").isEqualTo("COMPLETED");
    }

    @Test
    void shouldUpdateJob() {
        UpdateScheduledJobRequest request = new UpdateScheduledJobRequest(
                "Updated",
                null,
                JobTriggerType.CRON,
                "0 3 * * *",
                null,
                null,
                "Europe/Moscow",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                true,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
        ScheduledJob job = scheduledJob();
        job.setName("Updated");
        job.setCronExpression("0 3 * * *");
        when(scheduleService.updateJob(eq(10L), eq(request))).thenReturn(Mono.just(job));

        webTestClient.patch()
                .uri("/api/v1/schedule/10")
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(10)
                .jsonPath("$.name").isEqualTo("Updated")
                .jsonPath("$.cronExpression").isEqualTo("0 3 * * *");
    }

    @Test
    void shouldRescheduleJob() {
        RescheduleJobRequest request = new RescheduleJobRequest(
                JobTriggerType.INTERVAL,
                null,
                900_000L,
                null,
                "Europe/Moscow",
                true
        );
        ScheduledJob job = scheduledJob();
        job.setTriggerType(JobTriggerType.INTERVAL);
        job.setCronExpression(null);
        job.setIntervalMs(900_000L);
        when(scheduleService.rescheduleJob(eq(10L), eq(request))).thenReturn(Mono.just(job));

        webTestClient.patch()
                .uri("/api/v1/schedule/10/reschedule")
                .bodyValue(request)
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.id").isEqualTo(10)
                .jsonPath("$.triggerType").isEqualTo("INTERVAL")
                .jsonPath("$.intervalMs").isEqualTo(900000);
    }

    private CreateScheduledJobRequest request() {
        return new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "broken",
                null,
                null,
                "Europe/Moscow",
                "com.example.Handler",
                "{}",
                3L,
                300_000L,
                true
        );
    }

    private SchedulePreviewResponse validPreview() {
        return new SchedulePreviewResponse(true, "Europe/Moscow", List.of(), List.of(), List.of(), null, null);
    }

    private SchedulePreviewResponse invalidPreview() {
        return new SchedulePreviewResponse(
                false,
                "Europe/Moscow",
                List.of(new FieldValidationError("cronExpression", "invalid_cron", "Invalid cron")),
                List.of(),
                List.of(),
                null,
                null
        );
    }

    private ScheduledJob scheduledJob() {
        ScheduledJob job = new ScheduledJob();
        job.setId(10L);
        job.setName("Sync");
        job.setDescription("Description");
        job.setTriggerType(JobTriggerType.CRON);
        job.setCronExpression("0 2 * * *");
        job.setTimeZone("Europe/Moscow");
        job.setHandlerClass("com.example.Handler");
        job.setStatus(JobStatus.COMPLETED);
        job.setCreatedAt(Instant.parse("2026-05-06T00:00:00Z"));
        job.setUpdatedAt(Instant.parse("2026-05-06T00:00:01Z"));
        job.setEnabled(true);
        return job;
    }

    private JobExecution execution() {
        JobExecution execution = new JobExecution();
        execution.setId(20L);
        execution.setScheduledJobId(10L);
        execution.setStatus(JobStatus.COMPLETED);
        execution.setStartedAt(Instant.parse("2026-05-06T00:00:00Z"));
        execution.setFinishedAt(Instant.parse("2026-05-06T00:00:01Z"));
        execution.setDurationMs(1000L);
        return execution;
    }
}
