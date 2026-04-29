package com.svedentsov.qa.schedule.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobHandlerValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleValidationServiceTest {

    private ScheduleValidationService service;

    @BeforeEach
    void setUp() {
        CronExpressionValidator cronExpressionValidator = new CronExpressionValidator();
        ScheduleCalculationService calculationService = new ScheduleCalculationService(cronExpressionValidator);
        service = new ScheduleValidationService(
                new ObjectMapper(),
                cronExpressionValidator,
                new JobHandlerValidator(),
                calculationService
        );
    }

    @Test
    void shouldReturnFieldErrorsForInvalidCronAndJson() {
        CreateScheduledJobRequest request = validRequest("broken", "{");

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-04-29T10:00:00Z"));

        assertFalse(response.valid());
        assertTrue(response.errors().stream().anyMatch(error -> "cronExpression".equals(error.field())));
        assertTrue(response.errors().stream().anyMatch(error -> "parameters".equals(error.field())));
    }

    @Test
    void shouldReturnWarningsForLargeBatchAndExternalSource() {
        CreateScheduledJobRequest request = validRequest("0 2 * * *", "{\"source\":\"crm\",\"batchSize\":2000}");

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-04-28T20:00:00Z"));

        assertTrue(response.valid());
        assertEquals(2, response.warnings().size());
        assertEquals(5, response.nextRuns().size());
    }

    @Test
    void shouldRejectUnsupportedHandler() {
        CreateScheduledJobRequest request = new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                UnsupportedHandler.class.getName(),
                "{}",
                3L,
                300_000L,
                true
        );

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-04-28T20:00:00Z"));

        assertFalse(response.valid());
        assertTrue(response.errors().stream().anyMatch(error -> "handlerClass".equals(error.field())));
    }

    private CreateScheduledJobRequest validRequest(String cronExpression, String parameters) {
        return new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                cronExpression,
                null,
                null,
                "Europe/Moscow",
                TestRunnableHandler.class.getName(),
                parameters,
                3L,
                300_000L,
                true
        );
    }

    public static class TestRunnableHandler implements Runnable {
        public TestRunnableHandler() {
        }

        @Override
        public void run() {
        }
    }

    public static class UnsupportedHandler {
        public UnsupportedHandler() {
        }
    }
}
