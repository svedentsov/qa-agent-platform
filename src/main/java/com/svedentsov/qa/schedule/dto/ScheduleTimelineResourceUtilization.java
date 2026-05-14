package com.svedentsov.qa.schedule.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

public record ScheduleTimelineResourceUtilization(
        String id,
        String resourceCode,
        String name,
        String type,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant bucketStart,
        @JsonFormat(shape = JsonFormat.Shape.STRING)
        Instant bucketEnd,
        Double utilizationPercent,
        int usedUnits,
        int availableUnits,
        int activeItems,
        int capacity,
        Double thresholdPercent,
        boolean estimated,
        String severity,
        List<String> contributingItemIds
) {
    public ScheduleTimelineResourceUtilization {
        usedUnits = Math.max(0, usedUnits);
        availableUnits = Math.max(0, availableUnits);
        activeItems = Math.max(0, activeItems);
        capacity = Math.max(1, capacity);
        contributingItemIds = contributingItemIds == null ? List.of() : List.copyOf(contributingItemIds);
    }

    public ScheduleTimelineResourceUtilization(String id,
                                               String name,
                                               String type,
                                               Instant bucketStart,
                                               Instant bucketEnd,
                                               Double utilizationPercent,
                                               int activeItems,
                                               int capacity,
                                               boolean estimated,
                                               String severity) {
        this(id,
                id,
                name,
                type,
                bucketStart,
                bucketEnd,
                utilizationPercent,
                activeItems,
                Math.max(0, capacity - activeItems),
                activeItems,
                capacity,
                null,
                estimated,
                severity,
                List.of());
    }
}
