package com.svedentsov.qa.schedule.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.ParameterSchemaField;
import com.svedentsov.qa.schedule.dto.SchedulePreviewResponse;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobHandler;
import com.svedentsov.qa.schedule.model.JobHandlerMetadata;
import com.svedentsov.qa.schedule.model.JobHandlerRegistry;
import com.svedentsov.qa.schedule.model.JobHandlerValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleValidationServiceTest {

    private ScheduleValidationService service;

    @BeforeEach
    void setUp() {
        CronExpressionValidator cronExpressionValidator = new CronExpressionValidator();
        ScheduleCalculationService calculationService = new ScheduleCalculationService(cronExpressionValidator);
        JobHandlerRegistry jobHandlerRegistry = new JobHandlerRegistry(List.of(new SchemaHandler(), new StrictSchemaHandler()));
        service = new ScheduleValidationService(
                new ObjectMapper(),
                cronExpressionValidator,
                new JobHandlerValidator(jobHandlerRegistry),
                calculationService,
                jobHandlerRegistry,
                Clock.fixed(Instant.parse("2026-05-06T00:00:00Z"), ZoneOffset.UTC)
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
        assertTrue(response.warnings().stream().anyMatch(warning -> "high_batch_size".equals(warning.code())));
        assertTrue(response.warnings().stream().anyMatch(warning -> "external_source".equals(warning.code())));
        assertTrue(response.warnings().stream().allMatch(warning -> warning.recommendation() != null));
        assertEquals(5, response.nextRuns().size());
    }

    @Test
    void shouldReturnCronMetadataAndOnlyFutureRuns() {
        CreateScheduledJobRequest request = validRequest("0 2 * * *", "{\"source\":\"internal\",\"batchSize\":100}");

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-05-06T00:00:00Z"));

        assertTrue(response.valid());
        assertNotNull(response.cron());
        assertEquals("0 0 2 * * *", response.cron().normalizedExpression());
        assertTrue(response.nextRuns().stream()
                .allMatch(run -> run.scheduledAt().isAfter(Instant.parse("2026-05-06T00:00:00Z"))));
    }

    @Test
    void shouldValidateParametersAgainstHandlerSchema() {
        CreateScheduledJobRequest request = new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                SchemaHandler.class.getName(),
                "{\"source\":\"crm\",\"batchSize\":5000}",
                3L,
                300_000L,
                true
        );

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-05-06T00:00:00Z"));

        assertFalse(response.valid());
        assertTrue(response.errors().stream().anyMatch(error -> "parameters.batchSize".equals(error.field())));
    }

    @Test
    void shouldLimitPreviewCountToConfiguredMaximum() {
        CreateScheduledJobRequest request = validRequest("0 2 * * *", "{\"source\":\"internal\",\"batchSize\":100}");

        SchedulePreviewResponse response = service.validateAndPreview(request, 100, Instant.parse("2026-05-06T00:00:00Z"));

        assertTrue(response.valid());
        assertEquals(50, response.nextRuns().size());
    }

    @Test
    void shouldReportExpectedAndActualParameterTypes() {
        CreateScheduledJobRequest request = new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                SchemaHandler.class.getName(),
                "{\"source\":\"crm\",\"batchSize\":\"many\"}",
                3L,
                300_000L,
                true
        );

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-05-06T00:00:00Z"));

        assertFalse(response.valid());
        assertTrue(response.errors().stream()
                .anyMatch(error -> "parameters.batchSize".equals(error.field())
                        && error.message().contains("Ожидался тип параметра integer, получен строка")));
    }

    @Test
    void shouldWarnAboutUnknownParametersWhenHandlerDisallowsAdditionalFields() {
        CreateScheduledJobRequest request = new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                StrictSchemaHandler.class.getName(),
                "{\"source\":\"internal\",\"unexpected\":true}",
                0L,
                1L,
                true
        );

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-05-06T00:00:00Z"));

        assertTrue(response.valid());
        assertTrue(response.warnings().stream().anyMatch(warning -> "unknown_parameter".equals(warning.code())));
    }

    @Test
    void shouldRejectInvalidTimeZone() {
        CreateScheduledJobRequest request = new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Mars/Olympus",
                TestRunnableHandler.class.getName(),
                "{}",
                3L,
                300_000L,
                true
        );

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-05-06T00:00:00Z"));

        assertFalse(response.valid());
        assertTrue(response.errors().stream().anyMatch(error -> "timeZone".equals(error.field())));
    }

    @Test
    void shouldRejectInvalidRetryPolicy() {
        CreateScheduledJobRequest request = new CreateScheduledJobRequest(
                "Sync",
                "Description",
                JobTriggerType.CRON,
                "0 2 * * *",
                null,
                null,
                "Europe/Moscow",
                TestRunnableHandler.class.getName(),
                "{}",
                3L,
                300_000L,
                true,
                null,
                null,
                RetryStrategy.CUSTOM,
                0L,
                0.5D,
                -1L,
                "1000,nope"
        );

        SchedulePreviewResponse response = service.validateAndPreview(request, 5, Instant.parse("2026-05-06T00:00:00Z"));

        assertFalse(response.valid());
        assertTrue(response.errors().stream().anyMatch(error -> "retryInitialDelayMs".equals(error.field())));
        assertTrue(response.errors().stream().anyMatch(error -> "retryMultiplier".equals(error.field())));
        assertTrue(response.errors().stream().anyMatch(error -> "retryMaxDelayMs".equals(error.field())));
        assertTrue(response.errors().stream().anyMatch(error -> "retryDelaySequence".equals(error.field())));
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

    public static class SchemaHandler implements JobHandler, JobHandlerMetadata {
        @Override
        public void execute(com.svedentsov.qa.schedule.entity.ScheduledJob job) {
        }

        @Override
        public List<ParameterSchemaField> parameterSchema() {
            return List.of(
                    new ParameterSchemaField("source", "string", true, "Source system", null, List.of("internal", "crm"), null, null),
                    new ParameterSchemaField("batchSize", "integer", true, "Batch size", 100, List.of(), 1L, 1000L)
            );
        }
    }

    public static class StrictSchemaHandler implements JobHandler, JobHandlerMetadata {
        @Override
        public void execute(com.svedentsov.qa.schedule.entity.ScheduledJob job) {
        }

        @Override
        public boolean allowAdditionalParameters() {
            return false;
        }

        @Override
        public List<ParameterSchemaField> parameterSchema() {
            return List.of(new ParameterSchemaField(
                    "source",
                    "string",
                    true,
                    "Source system",
                    "internal",
                    List.of("internal"),
                    null,
                    null
            ));
        }
    }
}
