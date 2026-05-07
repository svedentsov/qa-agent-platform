package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record ParameterSchemaField(
        String name,
        String type,
        boolean required,
        String description,
        Object defaultValue,
        List<String> allowedValues,
        Long min,
        Long max
) {
    public ParameterSchemaField {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }
}
