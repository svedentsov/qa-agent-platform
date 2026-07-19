package com.svedentsov.qa.assistant.contract;

import java.util.Objects;
import java.util.UUID;

/** Evidence-ledger citation that is independent from chat and RAG presentation models. */
public record AssistantEvidenceCitation(
        UUID citationId,
        UUID assistantMessageId,
        int ordinal,
        UUID evidenceId,
        UUID sourceId,
        UUID versionId,
        String chunkId,
        String contentHash,
        String excerpt,
        String sourceName,
        Double score
) {
    public AssistantEvidenceCitation {
        citationId = Objects.requireNonNull(citationId, "citationId");
        assistantMessageId = Objects.requireNonNull(assistantMessageId, "assistantMessageId");
        evidenceId = Objects.requireNonNull(evidenceId, "evidenceId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        chunkId = Objects.requireNonNull(chunkId, "chunkId");
        contentHash = Objects.requireNonNull(contentHash, "contentHash");
        excerpt = Objects.requireNonNull(excerpt, "excerpt");
        sourceName = Objects.requireNonNull(sourceName, "sourceName");
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must be non-negative");
        }
        if (score != null && (!Double.isFinite(score) || score < 0.0d)) {
            throw new IllegalArgumentException("score must be finite and non-negative");
        }
    }
}
