package com.svedentsov.qa.schedule.dto;

import java.util.List;

public record ScheduledJobHandlerDescriptor(
        String id,
        String className,
        String displayName,
        String description,
        String category,
        boolean enabled,
        boolean allowAdditionalParameters,
        List<ParameterSchemaField> parameterSchema
) {
    public ScheduledJobHandlerDescriptor {
        parameterSchema = parameterSchema == null ? List.of() : List.copyOf(parameterSchema);
    }
}
