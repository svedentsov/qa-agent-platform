package com.svedentsov.qa.assistant.contract;

public record AssistantSourceFileStatus(AssistantSourceHandle handle, long versionNumber) {
    public AssistantSourceFileStatus {
        if (handle == null || versionNumber <= 0) {
            throw new IllegalArgumentException("handle and positive versionNumber are required");
        }
    }
}
