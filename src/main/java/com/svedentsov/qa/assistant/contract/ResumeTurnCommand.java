package com.svedentsov.qa.assistant.contract;

import java.util.Map;
import java.util.UUID;

public record ResumeTurnCommand(
        UUID commandId,
        UUID runId,
        UUID checkpointId,
        String actorId,
        Map<String, String> input
) {
    public ResumeTurnCommand {
        if (commandId == null) {
            throw new IllegalArgumentException("commandId is required");
        }
        if (runId == null || checkpointId == null) {
            throw new IllegalArgumentException("runId and checkpointId are required");
        }
        actorId = actorId == null ? "" : actorId.trim();
        input = input == null ? Map.of() : Map.copyOf(input);
    }
}
