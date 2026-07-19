package com.svedentsov.qa.audit.infrastructure;

import java.time.Instant;
import java.util.UUID;

/** Immutable native runtime fact plus the durable authorization snapshot of its task. */
public record AgentRuntimeAuditProjectionRow(
        UUID eventId,
        UUID runId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        long nativeSequence,
        String eventType,
        UUID toolCallId,
        String decisionType,
        String decisionTarget,
        String decisionActionSafety,
        String outcomeStatus,
        String failureCode,
        String capabilityProfile,
        UUID initiatorUserId,
        String resourceScopeType,
        String resourceScopeId,
        UUID executionId,
        UUID parentRunId,
        UUID parentExecutionId,
        UUID childRunId,
        UUID childExecutionId,
        String delegationStatus,
        Instant occurredAt
) {
}
