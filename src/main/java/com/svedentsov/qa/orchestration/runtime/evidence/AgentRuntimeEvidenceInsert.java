package com.svedentsov.qa.orchestration.runtime.evidence;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

record AgentRuntimeEvidenceInsert(
        UUID evidenceId,
        UUID runId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID toolCallId,
        int iteration,
        UUID sourceId,
        UUID versionId,
        String chunkId,
        String contentHash,
        String excerpt,
        String excerptHash,
        EvidenceRetrievalMethod retrievalMethod,
        Double score,
        Map<String, Object> metadata,
        Instant recordedAt
) {
}
