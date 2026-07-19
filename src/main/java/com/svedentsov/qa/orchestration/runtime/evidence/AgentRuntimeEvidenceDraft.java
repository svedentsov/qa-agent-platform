package com.svedentsov.qa.orchestration.runtime.evidence;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;

import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Evidence coordinates supplied by a source tool after authorization has succeeded. */
public record AgentRuntimeEvidenceDraft(
        UUID runId,
        UUID sessionId,
        UUID branchId,
        UUID turnId,
        UUID toolCallId,
        int iteration,
        String chunkId,
        String excerpt,
        EvidenceRetrievalMethod retrievalMethod,
        Double score,
        Map<String, Object> metadata
) {

    static final int MAX_EXCERPT_CHARS = 4000;

    public AgentRuntimeEvidenceDraft {
        runId = Objects.requireNonNull(runId, "runId");
        toolCallId = Objects.requireNonNull(toolCallId, "toolCallId");
        validateCorrelationShape(sessionId, branchId, turnId);
        validateDistinctCoordinates(runId, sessionId, branchId, turnId, toolCallId);
        if (iteration < 0) {
            throw new IllegalArgumentException("iteration must be non-negative");
        }
        chunkId = requireNonBlank(chunkId, "chunkId");
        excerpt = boundedExcerpt(excerpt);
        retrievalMethod = Objects.requireNonNull(retrievalMethod, "retrievalMethod");
        if (score != null && (!Double.isFinite(score) || score < 0.0d)) {
            throw new IllegalArgumentException("score must be finite and non-negative");
        }
        metadata = AgentRuntimeRedactor.redactMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata)
        );
    }

    public static AgentRuntimeEvidenceDraft forToolCall(
            AgentRuntimeCorrelationIds correlation,
            int iteration,
            String chunkId,
            String excerpt,
            EvidenceRetrievalMethod retrievalMethod,
            Double score,
            Map<String, Object> metadata
    ) {
        AgentRuntimeCorrelationIds ids = Objects.requireNonNull(correlation, "correlation");
        if (ids.toolCallId() == null) {
            throw new IllegalArgumentException("Evidence requires the active runtime toolCallId");
        }
        return new AgentRuntimeEvidenceDraft(
                ids.runId(),
                ids.sessionId(),
                ids.branchId(),
                ids.turnId(),
                ids.toolCallId(),
                iteration,
                chunkId,
                excerpt,
                retrievalMethod,
                score,
                metadata
        );
    }

    private static void validateCorrelationShape(UUID sessionId, UUID branchId, UUID turnId) {
        int present = (sessionId == null ? 0 : 1)
                + (branchId == null ? 0 : 1)
                + (turnId == null ? 0 : 1);
        if (present != 0 && present != 3) {
            throw new IllegalArgumentException(
                    "sessionId, branchId and turnId must be either all present or all absent"
            );
        }
    }

    private static void validateDistinctCoordinates(UUID... coordinates) {
        Set<UUID> distinct = new HashSet<>();
        for (UUID coordinate : coordinates) {
            if (coordinate != null && !distinct.add(coordinate)) {
                throw new IllegalArgumentException(
                        "Evidence correlation coordinates must not be conflated: " + coordinate
                );
            }
        }
    }

    private static String boundedExcerpt(String value) {
        String normalized = requireNonBlank(value, "excerpt");
        return normalized.length() <= MAX_EXCERPT_CHARS
                ? normalized
                : normalized.substring(0, MAX_EXCERPT_CHARS);
    }

    private static String requireNonBlank(String value, String name) {
        String normalized = Objects.requireNonNull(value, name).trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return normalized;
    }
}
