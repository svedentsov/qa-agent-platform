package com.svedentsov.qa.orchestration.runtime.schedule;

/**
 * Доменная ошибка нормализации параметров планового запуска агентского runtime.
 */
final class ScheduledAgentRuntimeRequestValidationException extends RuntimeException {

    static final String FAILURE_TYPE = "SCHEDULED_RUNTIME_INVALID_PARAMETERS";

    private final String fieldName;

    private ScheduledAgentRuntimeRequestValidationException(String fieldName, String message, Throwable cause) {
        super(message, cause);
        this.fieldName = fieldName;
    }

    static ScheduledAgentRuntimeRequestValidationException invalidField(String fieldName, RuntimeException cause) {
        return new ScheduledAgentRuntimeRequestValidationException(
                fieldName,
                "Параметры планового запуска агента некорректны: поле `" + fieldName + "` имеет неподдерживаемый формат.",
                cause
        );
    }

    String fieldName() {
        return fieldName;
    }

    String failureType() {
        return FAILURE_TYPE;
    }

    String safeMessage() {
        return getMessage();
    }
}
