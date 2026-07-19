package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingAssessment;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/** Persisted evidence lineage. Source/version/hash coordinates are immutable. */
public record AgentRuntimeEvidenceRecord(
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
        Instant recordedAt,
        GroundingAssessment groundingAssessment
) {

    public AgentRuntimeEvidenceRecord {
        evidenceId = Objects.requireNonNull(evidenceId, "evidenceId");
        runId = Objects.requireNonNull(runId, "runId");
        toolCallId = Objects.requireNonNull(toolCallId, "toolCallId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        chunkId = Objects.requireNonNull(chunkId, "chunkId");
        contentHash = Objects.requireNonNull(contentHash, "contentHash");
        excerpt = Objects.requireNonNull(excerpt, "excerpt");
        excerptHash = Objects.requireNonNull(excerptHash, "excerptHash");
        retrievalMethod = Objects.requireNonNull(retrievalMethod, "retrievalMethod");
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
        recordedAt = Objects.requireNonNull(recordedAt, "recordedAt");
        groundingAssessment = Objects.requireNonNull(groundingAssessment, "groundingAssessment");
    }
}
