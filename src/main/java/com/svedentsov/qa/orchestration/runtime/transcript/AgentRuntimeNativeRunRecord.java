package com.svedentsov.qa.orchestration.runtime.transcript;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

public record AgentRuntimeNativeRunRecord(
    UUID runId,
    UUID sessionId,
    UUID branchId,
    UUID turnId,
    UUID taskId,
    AgentRuntimeNativeRunStatus status,
    String capabilityProfile,
    String toolsetFingerprint,
    String seedPayloadJson,
    String seedPayloadHash,
    long nextSequence,
    int iteration,
    int agentCallCount,
    String finalAnswer,
    String failureCode,
    String leaseOwner,
    UUID leaseToken,
    Instant leaseExpiresAt,
    Instant createdAt,
    Instant updatedAt,
    Instant terminalAt,
    long optimisticVersion
) {
    public AgentRuntimeNativeRunRecord {
        runId = Objects.requireNonNull(runId, "runId");
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        taskId = Objects.requireNonNull(taskId, "taskId");
        status = Objects.requireNonNull(status, "status");
        capabilityProfile = requireText(capabilityProfile, "capabilityProfile");
        toolsetFingerprint = requireText(toolsetFingerprint, "toolsetFingerprint");
        seedPayloadJson = requireText(seedPayloadJson, "seedPayloadJson");
        seedPayloadHash = requireText(seedPayloadHash, "seedPayloadHash");
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
        updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public AgentRuntimeCorrelationIds correlation() {
        AgentRuntimeCorrelationIds ids = AgentRuntimeCorrelationIds.forAcceptedTurn(
            new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                new AgentRuntimeCorrelationIds.SessionId(sessionId),
                new AgentRuntimeCorrelationIds.BranchId(branchId),
                new AgentRuntimeCorrelationIds.TurnId(turnId)
            ),
            new AgentRuntimeCorrelationIds.TaskId(taskId),
            new AgentRuntimeCorrelationIds.RunId(runId),
            null,
            null
        );
        return ids;
    }

    private static String requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value.trim();
    }
}
