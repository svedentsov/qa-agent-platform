package com.svedentsov.qa.schedule.dto;

public record FieldValidationError(
        String field,
        String code,
        String message
) {}
