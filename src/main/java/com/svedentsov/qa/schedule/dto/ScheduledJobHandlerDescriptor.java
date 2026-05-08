package com.svedentsov.qa.schedule.dto;

import com.svedentsov.qa.schedule.model.ScheduleMappingLevel;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;

import java.util.List;

public record ScheduledJobHandlerDescriptor(
        String id,
        String className,
        String displayName,
        String description,
        String category,
        boolean enabled,
        boolean allowAdditionalParameters,
        List<ParameterSchemaField> parameterSchema,
        ScheduleTargetType targetType,
        String targetName,
        ScheduleMappingLevel level,
        String owner,
        String schemaId,
        String schemaVersion,
        String jsonSchema,
        String samplePayload,
        List<String> requiredInputs
) {
    public ScheduledJobHandlerDescriptor {
        parameterSchema = parameterSchema == null ? List.of() : List.copyOf(parameterSchema);
        requiredInputs = requiredInputs == null ? List.of() : List.copyOf(requiredInputs);
    }

    public ScheduledJobHandlerDescriptor(String id,
                                         String className,
                                         String displayName,
                                         String description,
                                         String category,
                                         boolean enabled,
                                         boolean allowAdditionalParameters,
                                         List<ParameterSchemaField> parameterSchema) {
        this(
                id,
                className,
                displayName,
                description,
                category,
                enabled,
                allowAdditionalParameters,
                parameterSchema,
                null,
                null,
                ScheduleMappingLevel.INFO,
                null,
                null,
                "v1",
                null,
                null,
                List.of()
        );
    }
}
