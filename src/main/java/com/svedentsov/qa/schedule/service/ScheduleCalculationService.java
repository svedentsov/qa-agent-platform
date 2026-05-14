package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.CreateScheduledJobRequest;
import com.svedentsov.qa.schedule.dto.ScheduledRunPreview;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Service
public class ScheduleCalculationService {

    public static final String DEFAULT_TIME_ZONE = "Europe/Moscow";
    private static final DateTimeFormatter LOCAL_DATE_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter LOCAL_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final CronExpressionValidator cronExpressionValidator;

    public ScheduleCalculationService(CronExpressionValidator cronExpressionValidator) {
        this.cronExpressionValidator = cronExpressionValidator;
    }

    public ZoneId resolveZone(String timeZone) {
        if (timeZone == null || timeZone.isBlank()) {
            return ZoneId.of(DEFAULT_TIME_ZONE);
        }
        return ZoneId.of(timeZone.trim());
    }

    public String normalizedZoneId(String timeZone) {
        return resolveZone(timeZone).getId();
    }

    public List<ScheduledRunPreview> preview(CreateScheduledJobRequest request, int count, Instant now) {
        ZoneId zone = resolveZone(request.timeZone());
        List<Instant> instants = switch (request.triggerType()) {
            case CRON -> cronInstants(request.cronExpression(), count, now, zone);
            case INTERVAL -> intervalInstants(request.intervalMs(), count, now);
            case ONE_TIME -> oneTimeInstants(request.executeAt(), now, zone);
            case EVENT -> List.of();
        };

        List<ScheduledRunPreview> previews = new ArrayList<>();
        for (int i = 0; i < instants.size(); i++) {
            Instant scheduledAt = instants.get(i);
            ZonedDateTime local = ZonedDateTime.ofInstant(scheduledAt, zone);
            previews.add(new ScheduledRunPreview(
                    i + 1,
                    scheduledAt,
                    local.toLocalDateTime().toString(),
                    LOCAL_DATE_FORMAT.format(local),
                    LOCAL_TIME_FORMAT.format(local),
                    local.getDayOfWeek().name(),
                    zone.getId()
            ));
        }
        return previews;
    }

    public Instant firstNextExecution(CreateScheduledJobRequest request, Instant now) {
        List<ScheduledRunPreview> previews = preview(request, 1, now);
        return previews.isEmpty() ? null : previews.getFirst().scheduledAt();
    }

    public Instant nextExecutionAfter(ScheduledJob job, Instant from) {
        if (!job.isEnabled()) {
            return job.getNextExecutionAt();
        }
        if (JobTriggerType.ONE_TIME.equals(job.getTriggerType()) || JobTriggerType.EVENT.equals(job.getTriggerType())) {
            return null;
        }
        if (JobTriggerType.INTERVAL.equals(job.getTriggerType())) {
            Long intervalMs = job.getIntervalMs();
            return intervalMs == null || intervalMs <= 0 ? null : from.plusMillis(intervalMs);
        }
        if (JobTriggerType.CRON.equals(job.getTriggerType())) {
            ZoneId zone = resolveZone(job.getTimeZone());
            CronExpression cronExpression = cronExpressionValidator.parse(job.getCronExpression());
            ZonedDateTime next = cronExpression.next(ZonedDateTime.ofInstant(from, zone));
            return next == null ? null : next.toInstant();
        }
        return null;
    }

    public Instant parseExecuteAt(String executeAt, ZoneId zone) {
        if (executeAt == null || executeAt.isBlank()) {
            return null;
        }
        String value = executeAt.trim();
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (DateTimeParseException ignoredAgain) {
                return LocalDateTime.parse(value).atZone(zone).toInstant();
            }
        }
    }

    private List<Instant> cronInstants(String cronExpression, int count, Instant now, ZoneId zone) {
        CronExpression parsed = cronExpressionValidator.parse(cronExpression);
        List<Instant> instants = new ArrayList<>();
        ZonedDateTime cursor = ZonedDateTime.ofInstant(now, zone);
        for (int i = 0; i < count; i++) {
            ZonedDateTime next = parsed.next(cursor);
            if (next == null) {
                break;
            }
            instants.add(next.toInstant());
            cursor = next;
        }
        return instants;
    }

    private List<Instant> intervalInstants(Long intervalMs, int count, Instant now) {
        List<Instant> instants = new ArrayList<>();
        Instant cursor = now;
        for (int i = 0; i < count; i++) {
            cursor = cursor.plusMillis(intervalMs);
            instants.add(cursor);
        }
        return instants;
    }

    private List<Instant> oneTimeInstants(String executeAt, Instant now, ZoneId zone) {
        Instant instant = parseExecuteAt(executeAt, zone);
        if (instant == null || !instant.isAfter(now)) {
            return List.of();
        }
        return List.of(instant);
    }
}
