package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record SchedulePreviewResponse(
        boolean valid,
        String timeZone,
        List<FieldValidationError> errors,
        List<ScheduleWarning> warnings,
        List<ScheduledRunPreview> nextRuns,
        ExecutionEstimate executionEstimate,
        ReliabilityPreview reliability,
        CronPreview cron,
        ScheduleBindingPreview binding
) {
    public SchedulePreviewResponse(boolean valid,
                                   String timeZone,
                                   List<FieldValidationError> errors,
                                   List<ScheduleWarning> warnings,
                                   List<ScheduledRunPreview> nextRuns,
                                   ExecutionEstimate executionEstimate,
                                   ReliabilityPreview reliability) {
        this(valid, timeZone, errors, warnings, nextRuns, executionEstimate, reliability, null, null);
    }
}
