package com.svedentsov.qa.orchestration.runtime.grounding;

import java.util.Objects;
import java.util.UUID;

/** Neutral citation link. Presentation-specific RAG types belong in an adapter. */
public record GroundingCitation(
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

    public GroundingCitation {
        citationId = Objects.requireNonNull(citationId, "citationId");
        assistantMessageId = Objects.requireNonNull(assistantMessageId, "assistantMessageId");
        evidenceId = Objects.requireNonNull(evidenceId, "evidenceId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        chunkId = requireText(chunkId, "chunkId");
        contentHash = requireText(contentHash, "contentHash");
        excerpt = requireText(excerpt, "excerpt");
        sourceName = requireText(sourceName, "sourceName");
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must be non-negative");
        }
        if (score != null && (!Double.isFinite(score) || score < 0.0d)) {
            throw new IllegalArgumentException("score must be finite and non-negative");
        }
    }

    private static String requireText(String value, String name) {
        String text = Objects.requireNonNull(value, name).trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return text;
    }
}
