package com.svedentsov.qa.orchestration.runtime.schedule;

/**
 * Описывает вложенный компонент Scheduled Execution Mode Exception, используемый в контуре планировщика agent runtime.
 */
final class ScheduledExecutionModeException extends RuntimeException {

    private final String failureType;

    ScheduledExecutionModeException(String message, String failureType) {
        super(message);
        this.failureType = failureType;
    }

    String failureType() {
        return failureType;
    }

    String safeMessage() {
        return getMessage();
    }
}
