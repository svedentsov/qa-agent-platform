package com.svedentsov.qa.schedule.dto;

public record ScheduleResourceRequirementResponse(
        Long id,
        Long scheduledJobId,
        String resourceCode,
        String resourceName,
        String resourceType,
        int requiredUnits,
        String usageMode,
        String notes
) {
}
