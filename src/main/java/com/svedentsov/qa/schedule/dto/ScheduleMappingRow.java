package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;

import java.time.Instant;

public record ScheduleMappingRow(
        Long jobId,
        String jobName,
        String description,
        String handlerClass,
        ScheduleTargetType targetType,
        String targetName,
        String targetDisplayName,
        ScheduleMappingLevel level,
        String parameterSchemaId,
        int requiredInputsCount,
        Instant lastValidationAt,
        ScheduleValidationStatus lastValidationStatus,
        String lastValidationMessage,
        String owner,
        boolean enabled,
        JobStatus status
) {
}
