package com.svedentsov.qa.shared.task;

import com.svedentsov.qa.assistant.contract.AssistantInteractionMode;

import java.util.Objects;
import java.util.UUID;

/** Exact durable coordinates needed to close a user-only turn after process loss. */
record OrphanedTurnRecoveryCandidate(
        UUID taskId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID userMessageId,
        UUID clientTurnId,
        UUID journalId,
        UUID runtimeRunId,
        String userContent,
        AssistantInteractionMode interactionMode,
        String ownerUsername,
        String actorUserId
) {

    OrphanedTurnRecoveryCandidate {
        taskId = Objects.requireNonNull(taskId, "taskId");
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        userMessageId = Objects.requireNonNull(userMessageId, "userMessageId");
        clientTurnId = Objects.requireNonNull(clientTurnId, "clientTurnId");
        journalId = Objects.requireNonNull(journalId, "journalId");
        userContent = userContent == null ? "" : userContent;
        interactionMode = interactionMode == null ? AssistantInteractionMode.AGENT : interactionMode;
        ownerUsername = requireText(ownerUsername, "ownerUsername");
        actorUserId = requireText(actorUserId, "actorUserId");
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value.trim();
    }
}
