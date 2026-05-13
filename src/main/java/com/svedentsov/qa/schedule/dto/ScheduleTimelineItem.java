package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;

import java.time.Instant;
import java.util.List;

public record ScheduleTimelineItem(
        String itemId,
        Long scheduledJobId,
        Long executionId,
        String name,
        String description,
        String groupId,
        ScheduleTargetType targetType,
        String targetName,
        String handlerClass,
        JobTriggerType triggerType,
        String triggerLabel,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant scheduledAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant estimatedEndAt,
        String localStart,
        String localEnd,
        Long estimatedDurationMs,
        boolean durationEstimated,
        JobStatus status,
        boolean enabled,
        String severity,
        List<ScheduleWarning> warnings,
        List<ScheduleTimelineItemAction> actions
) {
    public ScheduleTimelineItem {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        actions = actions == null ? List.of() : List.copyOf(actions);
    }
}
