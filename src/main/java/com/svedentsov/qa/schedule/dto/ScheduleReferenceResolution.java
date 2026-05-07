package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record ScheduleReferenceResolution(
        ScheduleBindingPreview binding,
        List<FieldValidationError> errors
) {}
