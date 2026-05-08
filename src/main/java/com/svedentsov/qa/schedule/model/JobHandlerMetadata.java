package com.svedentsov.qa.schedule.model;

import com.svedentsov.qa.schedule.dto.ParameterSchemaField;

import java.util.List;

public interface JobHandlerMetadata {

    default String displayName() {
        return getClass().getSimpleName();
    }

    default String description() {
        return "Обработчик запланированной задачи";
    }

    default String category() {
        return "job-handler";
    }

    default boolean enabled() {
        return true;
    }

    default boolean allowAdditionalParameters() {
        return true;
    }

    default ScheduleTargetType targetType() {
        return null;
    }

    default String targetName() {
        return null;
    }

    default ScheduleMappingLevel level() {
        return ScheduleMappingLevel.INFO;
    }

    default String owner() {
        return null;
    }

    default String schemaId() {
        return null;
    }

    default String schemaVersion() {
        return "v1";
    }

    default String jsonSchema() {
        return null;
    }

    default String samplePayload() {
        return null;
    }

    default List<String> requiredInputs() {
        return parameterSchema().stream()
                .filter(ParameterSchemaField::required)
                .map(ParameterSchemaField::name)
                .toList();
    }

    default List<ParameterSchemaField> parameterSchema() {
        return List.of();
    }
}
