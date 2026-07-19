package com.svedentsov.qa.orchestration.runtime.transcript;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public record AgentRuntimeNativeEventRecord(
    UUID eventId,
    UUID runId,
    UUID sessionId,
    UUID branchId,
    UUID turnId,
    UUID taskId,
    long sequence,
    AgentRuntimeNativeEventType eventType,
    UUID toolCallId,
    String decisionType,
    AgentRuntimeActionSafety actionSafety,
    String idempotencyKey,
    String outcomeStatus,
    String failureCode,
    String payloadJson,
    String payloadHash,
    String providerUsageJson,
    List<UUID> evidenceIds,
    Instant createdAt
) {
    public AgentRuntimeNativeEventRecord {
        eventId = Objects.requireNonNull(eventId, "eventId");
        runId = Objects.requireNonNull(runId, "runId");
        sessionId = Objects.requireNonNull(sessionId, "sessionId");
        branchId = Objects.requireNonNull(branchId, "branchId");
        turnId = Objects.requireNonNull(turnId, "turnId");
        taskId = Objects.requireNonNull(taskId, "taskId");
        eventType = Objects.requireNonNull(eventType, "eventType");
        payloadJson = Objects.requireNonNull(payloadJson, "payloadJson");
        payloadHash = Objects.requireNonNull(payloadHash, "payloadHash");
        providerUsageJson = providerUsageJson == null ? "{}" : providerUsageJson;
        evidenceIds = List.copyOf(evidenceIds == null ? List.of() : evidenceIds);
        createdAt = Objects.requireNonNull(createdAt, "createdAt");
    }
}
