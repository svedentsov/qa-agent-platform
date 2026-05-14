package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
public class ScheduleOccurrenceService {

    private static final int DEFAULT_MAX_OCCURRENCES_PER_JOB = 1_000;

    private final ScheduleCalculationService calculationService;

    public ScheduleOccurrenceService(ScheduleCalculationService calculationService) {
        this.calculationService = calculationService;
    }

    public List<ScheduleOccurrence> expectedRuns(List<ScheduledJob> jobs,
                                                 Instant start,
                                                 Instant end,
                                                 int maxPerJob) {
        int limit = maxPerJob <= 0 ? DEFAULT_MAX_OCCURRENCES_PER_JOB : maxPerJob;
        return jobs.stream()
                .filter(ScheduledJob::isEnabled)
                .flatMap(job -> expectedRuns(job, start, end, limit).stream())
                .toList();
    }

    public List<ScheduleOccurrence> expectedRuns(ScheduledJob job,
                                                 Instant start,
                                                 Instant end,
                                                 int maxPerJob) {
        if (job == null || job.getTriggerType() == null || start == null || end == null || !start.isBefore(end)) {
            return List.of();
        }
        try {
            if (JobTriggerType.ONE_TIME.equals(job.getTriggerType())) {
                return oneTimeOccurrence(job, start, end).map(List::of).orElseGet(List::of);
            }
            if (JobTriggerType.EVENT.equals(job.getTriggerType())) {
                return List.of();
            }
            if (JobTriggerType.INTERVAL.equals(job.getTriggerType())) {
                return intervalOccurrences(job, start, end, maxPerJob);
            }
            if (JobTriggerType.CRON.equals(job.getTriggerType())) {
                return cronOccurrences(job, start, end, maxPerJob);
            }
        } catch (RuntimeException ignored) {
            return List.of();
        }
        return List.of();
    }

    private Optional<ScheduleOccurrence> oneTimeOccurrence(ScheduledJob job, Instant start, Instant end) {
        Instant executeAt = job.getExecuteAt();
        if (executeAt == null || executeAt.isBefore(start) || !executeAt.isBefore(end)) {
            return Optional.empty();
        }
        return Optional.of(occurrence(job, executeAt));
    }

    private List<ScheduleOccurrence> intervalOccurrences(ScheduledJob job,
                                                         Instant start,
                                                         Instant end,
                                                         int maxPerJob) {
        Long intervalMs = job.getIntervalMs();
        if (intervalMs == null || intervalMs <= 0) {
            return List.of();
        }
        Instant cursor = job.getCreatedAt() == null ? start : job.getCreatedAt();
        if (cursor.isBefore(start)) {
            long distance = Duration.between(cursor, start).toMillis();
            long steps = Math.max(0L, distance / intervalMs);
            cursor = cursor.plusMillis(steps * intervalMs);
            while (cursor.isBefore(start)) {
                cursor = cursor.plusMillis(intervalMs);
            }
        }

        List<ScheduleOccurrence> runs = new ArrayList<>();
        while (cursor.isBefore(end) && runs.size() < maxPerJob) {
            runs.add(occurrence(job, cursor));
            cursor = cursor.plusMillis(intervalMs);
        }
        return runs;
    }

    private List<ScheduleOccurrence> cronOccurrences(ScheduledJob job,
                                                     Instant start,
                                                     Instant end,
                                                     int maxPerJob) {
        Instant cursor = start.minusMillis(1);
        List<ScheduleOccurrence> runs = new ArrayList<>();
        for (int i = 0; i < maxPerJob; i++) {
            Instant next = calculationService.nextExecutionAfter(job, cursor);
            if (next == null || !next.isBefore(end) || !next.isAfter(cursor)) {
                break;
            }
            if (!next.isBefore(start)) {
                runs.add(occurrence(job, next));
            }
            cursor = next;
        }
        return runs;
    }

    private ScheduleOccurrence occurrence(ScheduledJob job, Instant scheduledAt) {
        return new ScheduleOccurrence(job, scheduledAt);
    }

    public record ScheduleOccurrence(ScheduledJob job, Instant scheduledAt) {
    }
}
