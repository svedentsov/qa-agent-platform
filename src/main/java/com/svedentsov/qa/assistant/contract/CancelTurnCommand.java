package com.svedentsov.qa.assistant.contract;

import java.util.UUID;

public record CancelTurnCommand(UUID commandId, UUID runId, String actorId, String reason) {
    public CancelTurnCommand {
        if (commandId == null) {
            throw new IllegalArgumentException("commandId is required");
        }
        if (runId == null) {
            throw new IllegalArgumentException("runId is required");
        }
        actorId = actorId == null ? "" : actorId.trim();
        reason = reason == null ? "" : reason.trim();
    }
}
