package com.svedentsov.qa.shared.task;

import java.util.UUID;

public class BusySessionException extends RuntimeException {

    private final UUID sessionId;
    private final UUID activeTaskId;
    private final String policy;

    public BusySessionException(UUID sessionId, UUID activeTaskId, String policy) {
        super("Сессия уже выполняет активную задачу.");
        this.sessionId = sessionId;
        this.activeTaskId = activeTaskId;
        this.policy = policy == null || policy.isBlank() ? "REJECT" : policy.trim();
    }

    public UUID sessionId() {
        return sessionId;
    }

    public UUID activeTaskId() {
        return activeTaskId;
    }

    public String policy() {
        return policy;
    }
}
