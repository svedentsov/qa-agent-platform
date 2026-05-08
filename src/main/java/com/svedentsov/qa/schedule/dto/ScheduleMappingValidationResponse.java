package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.ScheduleValidationStatus;

import java.time.Instant;
import java.util.List;

public record ScheduleMappingValidationResponse(
        Long jobId,
        ScheduleValidationStatus status,
        String message,
        Instant validatedAt,
        List<String> missingInputs
) {
    public ScheduleMappingValidationResponse {
        missingInputs = missingInputs == null ? List.of() : List.copyOf(missingInputs);
    }
}
