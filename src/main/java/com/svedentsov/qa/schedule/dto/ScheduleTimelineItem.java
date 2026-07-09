package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;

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
        ScheduledExecutionMode executionMode,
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
        List<ScheduleTimelineItemAction> actions,
        List<ScheduleResourceRequirementResponse> resourceRequirements,
        int laneIndex,
        int laneCount,
        int blockingConflictCount,
        String actionAvailabilityReason
) {
    public ScheduleTimelineItem {
        warnings = warnings == null ? List.of() : List.copyOf(warnings);
        actions = actions == null ? List.of() : List.copyOf(actions);
        resourceRequirements = resourceRequirements == null ? List.of() : List.copyOf(resourceRequirements);
        laneIndex = Math.max(0, laneIndex);
        laneCount = Math.max(1, laneCount);
        blockingConflictCount = Math.max(0, blockingConflictCount);
    }

    public ScheduleTimelineItem(String itemId,
                                Long scheduledJobId,
                                Long executionId,
                                String name,
                                String description,
                                String groupId,
                                ScheduleTargetType targetType,
                                String targetName,
                                String handlerClass,
                                ScheduledExecutionMode executionMode,
                                JobTriggerType triggerType,
                                String triggerLabel,
                                Instant scheduledAt,
                                Instant estimatedEndAt,
                                String localStart,
                                String localEnd,
                                Long estimatedDurationMs,
                                boolean durationEstimated,
                                JobStatus status,
                                boolean enabled,
                                String severity,
                                List<ScheduleWarning> warnings,
                                List<ScheduleTimelineItemAction> actions) {
        this(itemId,
                scheduledJobId,
                executionId,
                name,
                description,
                groupId,
                targetType,
                targetName,
                handlerClass,
                executionMode,
                triggerType,
                triggerLabel,
                scheduledAt,
                estimatedEndAt,
                localStart,
                localEnd,
                estimatedDurationMs,
                durationEstimated,
                status,
                enabled,
                severity,
                warnings,
                actions,
                List.of(),
                0,
                1,
                0,
                null);
    }

    public ScheduleTimelineItem(String itemId,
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
                                Instant scheduledAt,
                                Instant estimatedEndAt,
                                String localStart,
                                String localEnd,
                                Long estimatedDurationMs,
                                boolean durationEstimated,
                                JobStatus status,
                                boolean enabled,
                                String severity,
                                List<ScheduleWarning> warnings,
                                List<ScheduleTimelineItemAction> actions,
                                List<ScheduleResourceRequirementResponse> resourceRequirements,
                                int laneIndex,
                                int laneCount,
                                int blockingConflictCount,
                                String actionAvailabilityReason) {
        this(itemId,
                scheduledJobId,
                executionId,
                name,
                description,
                groupId,
                targetType,
                targetName,
                handlerClass,
                null,
                triggerType,
                triggerLabel,
                scheduledAt,
                estimatedEndAt,
                localStart,
                localEnd,
                estimatedDurationMs,
                durationEstimated,
                status,
                enabled,
                severity,
                warnings,
                actions,
                resourceRequirements,
                laneIndex,
                laneCount,
                blockingConflictCount,
                actionAvailabilityReason);
    }
}
