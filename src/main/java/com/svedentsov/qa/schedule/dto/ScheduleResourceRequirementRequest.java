package com.svedentsov.qa.schedule.dto;

public record ScheduleResourceRequirementRequest(
        String resourceCode,
        Integer requiredUnits,
        String usageMode,
        String notes
) {
}
