package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ScheduleOccurrenceServiceTest {

    private final ScheduleCalculationService calculationService = new ScheduleCalculationService(new CronExpressionValidator());
    private final ScheduleOccurrenceService service = new ScheduleOccurrenceService(calculationService);

    @Test
    void shouldBuildOneTimeOccurrencesInsideWindow() {
        ScheduledJob job = job(1L, JobTriggerType.ONE_TIME);
        job.setExecuteAt(Instant.parse("2026-05-13T10:00:00Z"));

        List<ScheduleOccurrenceService.ScheduleOccurrence> runs = service.expectedRuns(
                job,
                Instant.parse("2026-05-13T09:00:00Z"),
                Instant.parse("2026-05-13T11:00:00Z"),
                10
        );

        assertEquals(1, runs.size());
        assertEquals(Instant.parse("2026-05-13T10:00:00Z"), runs.getFirst().scheduledAt());
    }

    @Test
    void shouldBuildIntervalOccurrencesWithLimit() {
        ScheduledJob job = job(1L, JobTriggerType.INTERVAL);
        job.setCreatedAt(Instant.parse("2026-05-13T08:00:00Z"));
        job.setIntervalMs(30L * 60L * 1000L);

        List<ScheduleOccurrenceService.ScheduleOccurrence> runs = service.expectedRuns(
                job,
                Instant.parse("2026-05-13T09:00:00Z"),
                Instant.parse("2026-05-13T11:00:00Z"),
                3
        );

        assertEquals(3, runs.size());
        assertEquals(Instant.parse("2026-05-13T09:00:00Z"), runs.get(0).scheduledAt());
        assertEquals(Instant.parse("2026-05-13T10:00:00Z"), runs.get(2).scheduledAt());
    }

    @Test
    void shouldBuildCronOccurrencesInScheduleTimezone() {
        ScheduledJob job = job(1L, JobTriggerType.CRON);
        job.setCronExpression("0 10 * * *");
        job.setTimeZone("Europe/Moscow");

        List<ScheduleOccurrenceService.ScheduleOccurrence> runs = service.expectedRuns(
                job,
                Instant.parse("2026-05-13T00:00:00Z"),
                Instant.parse("2026-05-14T00:00:00Z"),
                10
        );

        assertEquals(1, runs.size());
        assertEquals(Instant.parse("2026-05-13T07:00:00Z"), runs.getFirst().scheduledAt());
    }

    @Test
    void shouldNotForecastEventOccurrences() {
        ScheduledJob job = job(1L, JobTriggerType.EVENT);

        List<ScheduleOccurrenceService.ScheduleOccurrence> runs = service.expectedRuns(
                job,
                Instant.parse("2026-05-13T00:00:00Z"),
                Instant.parse("2026-05-14T00:00:00Z"),
                10
        );

        assertEquals(0, runs.size());
    }

    private ScheduledJob job(Long id, JobTriggerType triggerType) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        job.setName("job-" + id);
        job.setTriggerType(triggerType);
        job.setHandlerClass("example.Handler");
        job.setStatus(com.svedentsov.qa.schedule.model.JobStatus.PENDING);
        job.setCreatedAt(Instant.parse("2026-05-13T00:00:00Z"));
        job.setEnabled(true);
        return job;
    }
}
