package com.svedentsov.qa.orchestration.runtime.schedule;

/**
 * Описывает вложенный компонент Scheduled Gate Result Exception, используемый в контуре планировщика agent runtime.
 */
final class ScheduledGateResultException extends RuntimeException {

    private final String failureType;

    ScheduledGateResultException(String message, String failureType) {
        super(message);
        this.failureType = failureType;
    }

    String failureType() {
        return failureType;
    }
}
