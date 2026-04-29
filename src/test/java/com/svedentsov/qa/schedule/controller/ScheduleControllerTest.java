package com.svedentsov.qa.schedule.controller;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.FieldValidationError;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.infrastructure.JobExecutor;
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

    @BeforeEach
    void setUp() {
        webTestClient = WebTestClient.bindToController(new ScheduleController(scheduleService, jobExecutor)).build();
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
}
