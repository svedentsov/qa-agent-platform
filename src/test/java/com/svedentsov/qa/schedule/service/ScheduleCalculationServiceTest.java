package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.ScheduledRunPreview;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleCalculationServiceTest {

    private final ScheduleCalculationService service = new ScheduleCalculationService(new CronExpressionValidator());

    @Test
    void shouldBuildCronPreviewInMoscowTimeZone() {
        CreateScheduledJobRequest request = request(JobTriggerType.CRON, "0 2 * * *", null, null);

        List<ScheduledRunPreview> runs = service.preview(request, 2, Instant.parse("2026-04-28T20:00:00Z"));

        assertEquals(2, runs.size());
        assertEquals(Instant.parse("2026-04-28T23:00:00Z"), runs.get(0).scheduledAt());
        assertEquals("2026-04-29T02:00", runs.get(0).localDateTime());
        assertEquals("Europe/Moscow", runs.get(0).timeZone());
        assertEquals("02:00:00", runs.get(0).localTime());
        assertTrue(runs.get(0).scheduledAt().isAfter(Instant.parse("2026-04-28T20:00:00Z")));
    }

    @Test
    void shouldBuildIntervalPreview() {
        CreateScheduledJobRequest request = request(JobTriggerType.INTERVAL, null, 60_000L, null);

        List<ScheduledRunPreview> runs = service.preview(request, 2, Instant.parse("2026-04-29T10:00:00Z"));

        assertEquals(Instant.parse("2026-04-29T10:01:00Z"), runs.get(0).scheduledAt());
        assertEquals(Instant.parse("2026-04-29T10:02:00Z"), runs.get(1).scheduledAt());
    }

    @Test
    void shouldSkipPastOneTimeExecution() {
        CreateScheduledJobRequest request = request(JobTriggerType.ONE_TIME, null, null, "2026-04-29T09:00:00Z");

        List<ScheduledRunPreview> runs = service.preview(request, 5, Instant.parse("2026-04-29T10:00:00Z"));

        assertTrue(runs.isEmpty());
    }

    @Test
    void shouldReturnNoPreviewForEventTrigger() {
        CreateScheduledJobRequest request = request(JobTriggerType.EVENT, null, null, null);

        List<ScheduledRunPreview> runs = service.preview(request, 5, Instant.parse("2026-04-29T10:00:00Z"));

        assertTrue(runs.isEmpty());
    }

    private CreateScheduledJobRequest request(JobTriggerType triggerType,
                                              String cronExpression,
                                              Long intervalMs,
                                              String executeAt) {
        return new CreateScheduledJobRequest(
                "Sync",
                "Description",
                triggerType,
                cronExpression,
                intervalMs,
                executeAt,
                "Europe/Moscow",
                ScheduleValidationServiceTest.TestRunnableHandler.class.getName(),
                "{}",
                3L,
                300_000L,
                true
        );
    }
}
