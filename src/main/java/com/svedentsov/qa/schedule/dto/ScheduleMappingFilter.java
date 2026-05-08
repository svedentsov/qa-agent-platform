package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;
import com.svedentsov.qa.schedule.model.JobStatus;

public record ScheduleMappingFilter(
        String query,
        ScheduleTargetType targetType,
        ScheduleMappingLevel level,
        Boolean enabled,
        JobStatus status,
        ScheduleValidationStatus validationStatus,
        String owner,
        int page,
        int size,
        String sort
) {
}
