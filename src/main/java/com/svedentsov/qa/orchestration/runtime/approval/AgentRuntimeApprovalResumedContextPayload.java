package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированный сборщик полезной нагрузки контекста агентской среды для выполнения действия после возобновления подтверждения.
 */
final record AgentRuntimeApprovalResumedContextPayload(
        Map<String, Object> arguments,
        Map<String, Object> runtimeContext,
        String approvalId,
        String approvedBy,
        Map<String, Object> sideEffectCheckpoint
) {

    private static final String APPROVAL_ID = "approvalId";
    private static final String APPROVAL_RESUME = "agentRuntimeApprovalResume";
    private static final String APPROVED_BY = "approvedBy";
    private static final String SIDE_EFFECT_CHECKPOINT = "sideEffectCheckpoint";
    private static final String SIDE_EFFECT_CHECKPOINT_ID = "sideEffectCheckpointId";
    private static final String SIDE_EFFECT_CHECKPOINT_PERSISTED = "sideEffectCheckpointPersisted";
    private static final String SIDE_EFFECT_CHECKPOINT_SOURCE = "sideEffectCheckpointSource";

    AgentRuntimeApprovalResumedContextPayload {
        arguments = AgentRuntimeImmutableMaps.copyNestedNullableValues(arguments);
        runtimeContext = AgentRuntimeImmutableMaps.copyNestedNullableValues(runtimeContext);
        sideEffectCheckpoint = AgentRuntimeApprovalSideEffectCheckpoint.from(sideEffectCheckpoint).values();
    }

    static AgentRuntimeApprovalResumedContextPayload from(
            AgentRuntimeApprovalResumeContext resumeContext,
            PendingApproval approval
    ) {
        return new AgentRuntimeApprovalResumedContextPayload(
                resumeContext == null ? Map.of() : resumeContext.resumeMap("arguments"),
                resumeContext == null ? Map.of() : resumeContext.resumeMap("runtimeContext"),
                approval == null ? null : approval.getId(),
                approval == null ? null : approval.getApprovedBy(),
                resumeContext == null ? Map.of() : resumeContext.sideEffectCheckpoint()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> payload = new LinkedHashMap<>(arguments);
        payload.putAll(runtimeContext);
        payload.put(APPROVAL_ID, approvalId);
        payload.put(APPROVAL_RESUME, true);
        payload.put(APPROVED_BY, approvedBy);
        AgentRuntimeApprovalSideEffectCheckpoint checkpoint = AgentRuntimeApprovalSideEffectCheckpoint.from(sideEffectCheckpoint);
        if (checkpoint.present()) {
            payload.put(SIDE_EFFECT_CHECKPOINT, checkpoint.values());
            payload.put(SIDE_EFFECT_CHECKPOINT_ID, checkpoint.checkpointId());
            payload.put(SIDE_EFFECT_CHECKPOINT_PERSISTED, true);
            payload.put(SIDE_EFFECT_CHECKPOINT_SOURCE, checkpoint.source());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }

    /**
     * Applies the durable approval decision to an already security-validated resume payload.
     * No signed authority data is parsed or revalidated on this post-CAS path.
     */
    static Map<String, Object> withApprovalDecision(
            Map<String, Object> prevalidatedPayload,
            PendingApproval approval
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(prevalidatedPayload)
        );
        payload.put(APPROVAL_ID, approval == null ? null : approval.getId());
        payload.put(APPROVAL_RESUME, true);
        payload.put(APPROVED_BY, approval == null ? null : approval.getApprovedBy());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(payload);
    }
}
