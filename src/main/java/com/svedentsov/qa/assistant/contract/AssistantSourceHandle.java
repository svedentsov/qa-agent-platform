package com.svedentsov.qa.assistant.contract;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Public source identity projected without registry or storage internals. */
public record AssistantSourceHandle(
        UUID sourceId,
        UUID versionId,
        String displayName,
        List<String> aliases,
        String contentHash,
        String mimeType,
        long size,
        AssistantSourceLifecycleStatus status,
        AssistantSourceFailureCode failureCode,
        String failureMessage,
        Instant createdAt,
        Instant readyAt
) {
    public AssistantSourceHandle {
        aliases = aliases == null ? List.of() : List.copyOf(aliases);
    }
}
