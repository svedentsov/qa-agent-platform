package com.svedentsov.qa.orchestration.runtime.taskboard;

/**
 * Доменная ошибка нормализации входной полезной нагрузки задачи доски перед запуском агентского runtime.
 */
final class AgentTaskRuntimeRequestValidationException extends RuntimeException {

    static final String FAILURE_TYPE = "TASK_BOARD_RUNTIME_INVALID_INPUT";

    private final String fieldName;

    private AgentTaskRuntimeRequestValidationException(String fieldName, String message, Throwable cause) {
        super(message, cause);
        this.fieldName = fieldName;
    }

    static AgentTaskRuntimeRequestValidationException invalidField(String fieldName, RuntimeException cause) {
        return new AgentTaskRuntimeRequestValidationException(
                fieldName,
                "Входная полезная нагрузка задачи доски некорректна: поле `" + fieldName + "` имеет неподдерживаемый формат.",
                cause
        );
    }

    String fieldName() {
        return fieldName;
    }

    String failureType() {
        return FAILURE_TYPE;
    }
}
