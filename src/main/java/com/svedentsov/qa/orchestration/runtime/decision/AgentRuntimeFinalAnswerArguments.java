package com.svedentsov.qa.orchestration.runtime.decision;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Typed arguments of a {@code FINAL_ANSWER} decision. */
public record AgentRuntimeFinalAnswerArguments(
        String answer,
        List<UUID> usedEvidenceIds
) {

    public static final String USED_EVIDENCE_IDS_ARGUMENT = "usedEvidenceIds";
    private static final UUID NIL_UUID = new UUID(0L, 0L);

    public AgentRuntimeFinalAnswerArguments {
        answer = Objects.requireNonNull(answer, "Final answer is required");
        usedEvidenceIds = immutableEvidenceIds(usedEvidenceIds);
    }

    public static AgentRuntimeFinalAnswerArguments fromAnswer(String answer) {
        return new AgentRuntimeFinalAnswerArguments(answer, List.of());
    }

    public static AgentRuntimeFinalAnswerArguments fromAnswer(
            String answer,
            List<UUID> usedEvidenceIds
    ) {
        return new AgentRuntimeFinalAnswerArguments(answer, usedEvidenceIds);
    }

    public static String answerFrom(AgentRuntimeDecision decision) {
        Object answer = AgentRuntimeDecisionArgumentsSnapshot.from(decision).value("answer");
        return AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(answer);
    }

    public static String answerOrEmptyFrom(AgentRuntimeDecision decision) {
        String answer = answerFrom(decision);
        return answer == null ? "" : answer;
    }

    public static List<UUID> usedEvidenceIdsFrom(AgentRuntimeDecision decision) {
        Object raw = AgentRuntimeDecisionArgumentsSnapshot.from(decision)
                .value(USED_EVIDENCE_IDS_ARGUMENT);
        return parseUsedEvidenceIds(raw);
    }

    /** Parses the JSON boundary while preserving order and rejecting ambiguous manifests. */
    public static List<UUID> parseUsedEvidenceIds(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof Iterable<?> values)) {
            throw new IllegalArgumentException("usedEvidenceIds must be an ordered array of UUID values");
        }
        java.util.ArrayList<UUID> parsed = new java.util.ArrayList<>();
        for (Object value : values) {
            parsed.add(evidenceId(value));
        }
        return immutableEvidenceIds(parsed);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("answer", answer);
        arguments.put(
                USED_EVIDENCE_IDS_ARGUMENT,
                usedEvidenceIds.stream().map(UUID::toString).toList()
        );
        return AgentRuntimeImmutableMaps.copyNullableValues(arguments);
    }

    private static List<UUID> immutableEvidenceIds(List<UUID> values) {
        List<UUID> ids = List.copyOf(values == null ? List.of() : values);
        Set<UUID> distinct = new LinkedHashSet<>();
        for (UUID id : ids) {
            UUID value = Objects.requireNonNull(id, "usedEvidenceIds must not contain null");
            if (NIL_UUID.equals(value)) {
                throw new IllegalArgumentException("usedEvidenceIds must not contain the nil UUID");
            }
            if (!distinct.add(value)) {
                throw new IllegalArgumentException("usedEvidenceIds must not contain duplicates: " + value);
            }
        }
        return List.copyOf(distinct);
    }

    private static UUID evidenceId(Object raw) {
        if (raw instanceof UUID uuid) {
            return uuid;
        }
        String value = AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(raw);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("usedEvidenceIds must contain non-blank UUID values");
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Invalid usedEvidenceIds UUID: " + value, error);
        }
    }
}
