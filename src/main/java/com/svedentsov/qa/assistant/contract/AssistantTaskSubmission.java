package com.svedentsov.qa.assistant.contract;

import java.util.UUID;

/** Accepted background task returned by an assistant boundary. */
public record AssistantTaskSubmission(UUID taskId) {
    public AssistantTaskSubmission {
        if (taskId == null) {
            throw new IllegalArgumentException("taskId is required");
        }
    }
}
