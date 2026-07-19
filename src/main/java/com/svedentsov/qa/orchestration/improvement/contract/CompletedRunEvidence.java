package com.svedentsov.qa.orchestration.improvement.contract;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Neutral immutable view of one completed run used by improvement workflows. */
public record CompletedRunEvidence(
        UUID trajectoryId,
        UUID sourceTaskId,
        UUID sessionId,
        String interactionMode,
        String status,
        int eventCount,
        String finalEvent,
        boolean containsError,
        String userContentHash,
        String assistantContentHash,
        Instant createdAt,
        List<Map<String, Object>> trace,
        String executionProvenance,
        String integrityStatus,
        String integrityHash,
        boolean excludedFromLearning,
        boolean integrityVerified,
        UUID userMessageId,
        UUID assistantMessageId,
        Map<String, Object> evaluation
) {
    public CompletedRunEvidence {
        if (trajectoryId == null) {
            throw new IllegalArgumentException("trajectoryId обязателен");
        }
        List<Map<String, Object>> safeTrace = new ArrayList<>();
        if (trace != null) {
            for (Map<String, Object> event : trace) {
                safeTrace.add(event == null
                        ? Map.of()
                        : ImprovementContractValues.immutableMap(event));
            }
        }
        trace = List.copyOf(safeTrace);
        evaluation = ImprovementContractValues.immutableMap(evaluation);
    }

    public boolean productionLearningEligible() {
        return integrityVerified
                && !excludedFromLearning
                && "REAL".equals(executionProvenance)
                && "VERIFIED".equals(integrityStatus);
    }

    public List<String> evidenceRefs() {
        List<String> refs = new ArrayList<>();
        refs.add("trajectory:" + trajectoryId);
        if (assistantMessageId != null) {
            refs.add("assistantMessage:" + assistantMessageId);
        }
        if (sourceTaskId != null) {
            refs.add("task:" + sourceTaskId);
        }
        if (sessionId != null) {
            refs.add("session:" + sessionId);
        }
        return List.copyOf(refs);
    }
}
