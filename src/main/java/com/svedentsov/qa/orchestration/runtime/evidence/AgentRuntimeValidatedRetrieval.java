package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.grounding.GroundingClaim;
import com.svedentsov.qa.orchestration.source.SourceEvidenceResolution.AuthorizedSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A retrieval fact whose source identity has already crossed the server-side resolver/ACL boundary.
 * Runtime/provider maps are deliberately not capable of carrying this type.
 */
public record AgentRuntimeValidatedRetrieval(
        AuthorizedSource authorizedSource,
        String chunkId,
        String excerpt,
        EvidenceRetrievalMethod retrievalMethod,
        Double score,
        Map<String, Object> metadata,
        List<GroundingClaim> structuredClaims
) {

    public AgentRuntimeValidatedRetrieval(
            AuthorizedSource authorizedSource,
            String chunkId,
            String excerpt,
            EvidenceRetrievalMethod retrievalMethod,
            Double score,
            Map<String, Object> metadata
    ) {
        this(
                authorizedSource,
                chunkId,
                excerpt,
                retrievalMethod,
                score,
                metadata,
                List.of()
        );
    }

    private static final Set<String> UNTRUSTED_IDENTITY_KEYS = Set.of(
            "runId",
            "sessionId",
            "branchId",
            "turnId",
            "taskId",
            "executionId",
            "workspaceId",
            "toolCallId",
            "sourceId",
            "versionId",
            "contentHash",
            "run_id",
            "session_id",
            "branch_id",
            "turn_id",
            "task_id",
            "execution_id",
            "workspace_id",
            "tool_call_id",
            "source_id",
            "version_id",
            "content_hash",
            "trust",
            "trustBasis",
            "trustStatus",
            "freshness",
            "freshnessStatus",
            "contradiction",
            "contradictionStatus",
            "structuredClaims"
    );

    public AgentRuntimeValidatedRetrieval {
        authorizedSource = Objects.requireNonNull(authorizedSource, "authorizedSource");
        if (!authorizedSource.ready()) {
            throw new IllegalArgumentException("Validated retrieval requires a READY authorized source");
        }
        chunkId = requireNonBlank(chunkId, "chunkId");
        excerpt = boundedExcerpt(excerpt);
        retrievalMethod = Objects.requireNonNull(retrievalMethod, "retrievalMethod");
        if (score != null && (!Double.isFinite(score) || score < 0.0d)) {
            throw new IllegalArgumentException("score must be finite and non-negative");
        }
        metadata = safeMetadata(metadata);
        structuredClaims = List.copyOf(structuredClaims == null ? List.of() : structuredClaims);
    }

    String factKey() {
        return authorizedSource.sourceId()
                + "|" + authorizedSource.versionId()
                + "|" + chunkId
                + "|" + AgentRuntimeEvidenceLedgerService.sha256(excerpt);
    }

    private static Map<String, Object> safeMetadata(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        source.forEach((key, value) -> {
            if (key != null && !UNTRUSTED_IDENTITY_KEYS.contains(key)) {
                safe.put(key, value);
            }
        });
        return AgentRuntimeRedactor.redactMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(safe)
        );
    }

    private static String boundedExcerpt(String value) {
        String normalized = requireNonBlank(value, "excerpt");
        return normalized.length() <= AgentRuntimeEvidenceDraft.MAX_EXCERPT_CHARS
                ? normalized
                : normalized.substring(0, AgentRuntimeEvidenceDraft.MAX_EXCERPT_CHARS);
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
