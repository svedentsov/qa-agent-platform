package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

public record ScheduleTimelineConflict(
        String id,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant conflictAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant startAt,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant endAt,
        String reason,
        String severity,
        String handlerClass,
        String targetKey,
        List<Long> scheduledJobIds,
        List<String> scheduleNames,
        Double estimatedLoad,
        String recommendation,
        String conflictType,
        List<String> resourceCodes,
        int affectedResourceCount,
        Long overlapDurationMs,
        String primaryAction,
        String humanRecommendation
) {
    public ScheduleTimelineConflict {
        scheduledJobIds = scheduledJobIds == null ? List.of() : List.copyOf(scheduledJobIds);
        scheduleNames = scheduleNames == null ? List.of() : List.copyOf(scheduleNames);
        resourceCodes = resourceCodes == null ? List.of() : List.copyOf(resourceCodes);
        affectedResourceCount = Math.max(0, affectedResourceCount);
    }

    public ScheduleTimelineConflict(String id,
                                    Instant conflictAt,
                                    Instant startAt,
                                    Instant endAt,
                                    String reason,
                                    String severity,
                                    String handlerClass,
                                    String targetKey,
                                    List<Long> scheduledJobIds,
                                    List<String> scheduleNames,
                                    Double estimatedLoad,
                                    String recommendation) {
        this(id,
                conflictAt,
                startAt,
                endAt,
                reason,
                severity,
                handlerClass,
                targetKey,
                scheduledJobIds,
                scheduleNames,
                estimatedLoad,
                recommendation,
                recommendation,
                List.of(),
                0,
                overlapDuration(startAt, endAt),
                recommendation,
                recommendation);
    }

    private static Long overlapDuration(Instant startAt, Instant endAt) {
        if (startAt == null || endAt == null || !endAt.isAfter(startAt)) {
            return null;
        }
        return endAt.toEpochMilli() - startAt.toEpochMilli();
    }
}
