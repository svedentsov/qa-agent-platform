package com.svedentsov.qa.audit.infrastructure;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Privacy-bounded terminal assistant failure read from the append-only stream journal. */
public record AssistantTurnAuditProjectionRow(
        UUID eventId,
        UUID streamId,
        UUID commandId,
        UUID sessionId,
        long journalSequence,
        String ownerUserId,
        String provenance,
        String assistantOutcome,
        String errorCode,
        String safeMessage,
        String diagnosticReference,
        Map<String, Object> diagnostics,
        Instant occurredAt
) {

    public AssistantTurnAuditProjectionRow {
        diagnostics = Map.copyOf(diagnostics == null ? Map.of() : diagnostics);
    }
}
