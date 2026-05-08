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

    default List<ParameterSchemaField> parameterSchema() {
        return List.of();
    }
}
