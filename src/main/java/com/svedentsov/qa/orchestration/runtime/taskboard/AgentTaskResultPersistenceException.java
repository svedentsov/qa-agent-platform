package com.svedentsov.qa.orchestration.runtime.taskboard;

/** Signals that execution finished, but its durable terminal proof was not committed. */
public final class AgentTaskResultPersistenceException extends RuntimeException {

    public AgentTaskResultPersistenceException(String message, Throwable cause) {
        super(message, cause);
    }
}
