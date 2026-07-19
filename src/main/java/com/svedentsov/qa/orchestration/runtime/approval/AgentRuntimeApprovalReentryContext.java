package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationSnapshot;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketService;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Типизированное представление persisted JSON-контекста для возврата результата подтверждения в чат.
 */
final record AgentRuntimeApprovalReentryContext(
        Map<String, Object> context,
        Map<String, Object> resume,
        Map<String, Object> runtimeContext,
        AgentRuntimeCorrelationSnapshot runtimeCorrelation,
        List<UUID> evidenceIds
) {

    private static final String RESUME_KEY = "resume";
    private static final String RUNTIME_CONTEXT_KEY = "runtimeContext";

    static AgentRuntimeApprovalReentryContext from(Map<String, Object> context, AgentRuntimeObservation execution) {
        Map<String, Object> root = AgentRuntimeApprovalContextValues.mapValue(context);
        Map<String, Object> resume = AgentRuntimeApprovalContextValues.mapValue(root.get(RESUME_KEY));
        Map<String, Object> runtimeContext = AgentRuntimeApprovalContextValues.mapValue(resume.get(RUNTIME_CONTEXT_KEY));
        Map<String, Object> effectiveRuntime = new AgentRuntimeApprovalEffectiveRuntimeContext(runtimeContext, execution)
                .toMap();
        AgentRuntimeCorrelationSnapshot runtimeCorrelation = AgentRuntimeCorrelationSnapshot.fromPersistedMap(
                AgentRuntimeApprovalContextValues.mapValue(resume.get("runtimeCorrelation"))
        );
        Map<String, Object> contextPacket = contextPacket(root);
        if (runtimeCorrelation != null && !contextPacket.isEmpty()) {
            validateContextPacketCoordinates(contextPacket, runtimeCorrelation);
        }
        return new AgentRuntimeApprovalReentryContext(
                root,
                resume,
                effectiveRuntime,
                runtimeCorrelation,
                evidenceIds(contextPacket)
        );
    }

    String value(String key) {
        return AgentRuntimeApprovalContextValues.firstNonBlank(resumeValue(key), contextValue(key));
    }

    String resumeValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(resume.get(key));
    }

    String runtimeValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(runtimeContext.get(key));
    }

    Object runtimeRaw(String key) {
        return runtimeContext.get(key);
    }

    String traceTarget() {
        return AgentRuntimeApprovalContextValues.firstNonBlank(resumeValue("target"), runtimeValue("subagentTarget"));
    }

    boolean childContext() {
        return hasText(runtimeValue("childExecutionId"))
                || hasText(runtimeValue("parentExecutionId"))
                || Boolean.parseBoolean(runtimeValue("agentRuntimeDelegated"));
    }

    private String contextValue(String key) {
        return AgentRuntimeApprovalContextValues.stringValue(context.get(key));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static Map<String, Object> contextPacket(Map<String, Object> root) {
        Object raw = root.get(AgentContextPacketService.CONTEXT_KEY);
        if (raw == null) {
            return Map.of();
        }
        if (!(raw instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("Persisted approval ContextPacket must be a JSON object");
        }
        return AgentRuntimeApprovalContextValues.mapValue(raw);
    }

    private static List<UUID> evidenceIds(Map<String, Object> contextPacket) {
        if (contextPacket.isEmpty() || contextPacket.get("evidence") == null) {
            return List.of();
        }
        Object rawEvidence = contextPacket.get("evidence");
        if (!(rawEvidence instanceof List<?> values)) {
            throw new IllegalArgumentException("Persisted approval ContextPacket evidence must be an array");
        }
        List<UUID> result = new ArrayList<>(values.size());
        Set<UUID> unique = new LinkedHashSet<>();
        for (Object raw : values) {
            Map<String, Object> evidence = AgentRuntimeApprovalContextValues.mapValue(raw);
            if (evidence.isEmpty()) {
                throw new IllegalArgumentException("Persisted approval ContextPacket evidence entry must be an object");
            }
            UUID evidenceId = requiredUuid(evidence.get("evidenceId"), "evidence.evidenceId");
            if (!unique.add(evidenceId)) {
                throw new IllegalArgumentException("Persisted approval ContextPacket contains duplicate evidenceId");
            }
            result.add(evidenceId);
        }
        return List.copyOf(result);
    }

    private static void validateContextPacketCoordinates(
            Map<String, Object> contextPacket,
            AgentRuntimeCorrelationSnapshot correlation
    ) {
        requireMatchingCoordinate(contextPacket, "sessionId", correlation.sessionId());
        requireMatchingCoordinate(contextPacket, "branchId", correlation.branchId());
        requireMatchingCoordinate(contextPacket, "turnId", correlation.turnId());
        requireMatchingCoordinate(contextPacket, "taskId", correlation.taskId());
        requireMatchingCoordinate(contextPacket, "parentRunId", correlation.runId());
        if (correlation.toolCallId() != null) {
            requireMatchingCoordinate(contextPacket, "parentToolCallId", correlation.toolCallId());
        }
    }

    private static void requireMatchingCoordinate(
            Map<String, Object> contextPacket,
            String key,
            UUID expected
    ) {
        UUID actual = requiredUuid(contextPacket.get(key), "ContextPacket." + key);
        if (!Objects.equals(actual, expected)) {
            throw new IllegalArgumentException(
                    "Persisted approval ContextPacket coordinate " + key + " does not match runtimeCorrelation"
            );
        }
    }

    private static UUID requiredUuid(Object raw, String name) {
        if (raw instanceof UUID uuid) {
            return uuid;
        }
        String value = AgentRuntimeApprovalContextValues.stringValue(raw);
        if (!hasText(value)) {
            throw new IllegalArgumentException("Persisted approval " + name + " is required");
        }
        try {
            return UUID.fromString(value.trim());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Persisted approval " + name + " must be UUID", error);
        }
    }
}
