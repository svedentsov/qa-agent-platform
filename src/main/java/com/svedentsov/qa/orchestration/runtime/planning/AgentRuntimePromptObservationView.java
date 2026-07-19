package com.svedentsov.qa.orchestration.runtime.planning;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Planner-visible снимок одного observation.
 *
 * <p>В промпт попадает короткая форма сводки/сообщения, а сырые детали
 * наблюдения остаются за пределами контекста нативного для модели планировщика.</p>
 */
public record AgentRuntimePromptObservationView(
        String capabilityName,
        String status,
        String summary,
        Map<String, Object> message,
        List<String> committedEvidenceIds
) {

    public AgentRuntimePromptObservationView {
        capabilityName = textOrEmpty(capabilityName);
        status = textOrEmpty(status);
        summary = textOrEmpty(summary);
        message = AgentRuntimeImmutableMaps.copyNestedNullableValues(message);
        committedEvidenceIds = List.copyOf(committedEvidenceIds == null ? List.of() : committedEvidenceIds);
    }

    public AgentRuntimePromptObservationView(
            String capabilityName,
            String status,
            String summary,
            Map<String, Object> message
    ) {
        this(capabilityName, status, summary, message, List.of());
    }

    public static AgentRuntimePromptObservationView from(AgentRuntimeObservation observation) {
        return new AgentRuntimePromptObservationView(
                observation == null ? "" : observation.capabilityName(),
                observation == null || observation.status() == null ? "" : observation.status().name(),
                observation == null ? "" : observation.summary(),
                observation == null ? Map.of() : observation.plannerMessageLike(),
                committedEvidenceIds(observation)
        );
    }

    private static List<String> committedEvidenceIds(AgentRuntimeObservation observation) {
        if (observation == null || observation.details() == null) {
            return List.of();
        }
        Object raw = observation.details().get(
                AgentRuntimeGroundedEvidenceCoordinator.OBSERVATION_COMMITTED_EVIDENCE_IDS
        );
        if (!(raw instanceof Iterable<?> values)) {
            return List.of();
        }
        java.util.ArrayList<String> result = new java.util.ArrayList<>();
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            try {
                result.add(UUID.fromString(value.toString().trim()).toString());
            } catch (IllegalArgumentException ignored) {
                // Only coordinator-issued durable UUIDs cross the planner prompt boundary.
            }
        }
        return List.copyOf(result);
    }

    private static String textOrEmpty(String value) {
        return value == null ? "" : value;
    }
}
