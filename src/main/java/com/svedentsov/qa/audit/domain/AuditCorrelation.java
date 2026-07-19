package com.svedentsov.qa.audit.domain;

import java.util.UUID;

public record AuditCorrelation(
        String requestId,
        String correlationId,
        UUID causationEventId,
        String traceId,
        String spanId,
        String parentSpanId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID taskId,
        UUID runId,
        UUID executionId,
        UUID workspaceId,
        UUID toolCallId,
        UUID parentRunId
) {

    public static AuditCorrelation empty() {
        return new AuditCorrelation(
                null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null
        );
    }

    public AuditCorrelation withRequestId(String authoritativeRequestId) {
        return new AuditCorrelation(
                authoritativeRequestId, correlationId, causationEventId,
                traceId, spanId, parentSpanId, sessionId, branchId, turnId,
                taskId, runId, executionId, workspaceId, toolCallId, parentRunId
        );
    }
}
