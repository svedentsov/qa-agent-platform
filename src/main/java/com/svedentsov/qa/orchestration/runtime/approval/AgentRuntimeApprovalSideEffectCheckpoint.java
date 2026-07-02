package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.Map;

/**
 * Типизированный снимок контрольной точки побочного эффекта, сохраненной до пользовательского подтверждения.
 */
record AgentRuntimeApprovalSideEffectCheckpoint(
        Map<String, Object> values,
        String checkpointId,
        String source
) {

    private static final String CHECKPOINT_ID = "checkpointId";
    private static final String DEFAULT_SOURCE = "pending_approvals.context";
    private static final String STORAGE = "storage";

    AgentRuntimeApprovalSideEffectCheckpoint {
        values = AgentRuntimeImmutableMaps.copyNestedNullableValues(values);
        if (!values.isEmpty() && (checkpointId == null || checkpointId.isBlank())) {
            throw new IllegalArgumentException("Контрольная точка побочного эффекта должна содержать checkpointId.");
        }
    }

    static AgentRuntimeApprovalSideEffectCheckpoint from(Map<String, Object> source) {
        Map<String, Object> values = AgentRuntimeImmutableMaps.copyNestedNullableValues(source);
        if (values.isEmpty()) {
            return new AgentRuntimeApprovalSideEffectCheckpoint(Map.of(), null, DEFAULT_SOURCE);
        }
        String checkpointId = AgentRuntimeApprovalContextValues.stringValue(values.get(CHECKPOINT_ID));
        String checkpointSource = AgentRuntimeApprovalContextValues.firstNonBlank(
                AgentRuntimeApprovalContextValues.stringValue(values.get(STORAGE)),
                DEFAULT_SOURCE
        );
        return new AgentRuntimeApprovalSideEffectCheckpoint(values, checkpointId, checkpointSource);
    }

    boolean present() {
        return !values.isEmpty();
    }
}
