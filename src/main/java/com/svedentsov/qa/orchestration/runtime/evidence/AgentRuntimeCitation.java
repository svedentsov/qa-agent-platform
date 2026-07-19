package com.svedentsov.qa.orchestration.runtime.evidence;

import java.util.Objects;
import java.util.UUID;

/** Public citation coordinates derived from an immutable evidence record. */
public record AgentRuntimeCitation(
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

    public AgentRuntimeCitation(
            UUID citationId,
            UUID assistantMessageId,
            int ordinal,
            UUID evidenceId,
            UUID sourceId,
            UUID versionId,
            String chunkId,
            String contentHash,
            String excerpt
    ) {
        this(
                citationId,
                assistantMessageId,
                ordinal,
                evidenceId,
                sourceId,
                versionId,
                chunkId,
                contentHash,
                excerpt,
                sourceId == null ? null : sourceId.toString(),
                null
        );
    }

    public AgentRuntimeCitation {
        citationId = Objects.requireNonNull(citationId, "citationId");
        assistantMessageId = Objects.requireNonNull(assistantMessageId, "assistantMessageId");
        evidenceId = Objects.requireNonNull(evidenceId, "evidenceId");
        sourceId = Objects.requireNonNull(sourceId, "sourceId");
        versionId = Objects.requireNonNull(versionId, "versionId");
        chunkId = Objects.requireNonNull(chunkId, "chunkId");
        contentHash = Objects.requireNonNull(contentHash, "contentHash");
        excerpt = Objects.requireNonNull(excerpt, "excerpt");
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
