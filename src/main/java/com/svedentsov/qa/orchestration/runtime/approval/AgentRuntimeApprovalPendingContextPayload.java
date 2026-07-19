package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.time.Instant;
import java.nio.charset.StandardCharsets;

import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.SystemOrchestrationTimeSource;

/**
 * Типизированная модель JSON-контекста на стороне записи для ожидающего подтверждения побочного эффекта.
 */
record AgentRuntimeApprovalPendingContextPayload(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId,
        UUID approvalId,
        Instant requestedAt
) {

    AgentRuntimeApprovalPendingContextPayload(
            AgentCapability capability,
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId
    ) {
        this(
                capability,
                decision,
                state,
                taskId,
                new SystemOrchestrationIdSource().next("approval-context"),
                new SystemOrchestrationTimeSource().now());
    }

    Map<String, Object> toMap() {
        UUID checkpointId = derivedId("checkpoint", approvalId);
        UUID requestedActionId = derivedId("action", approvalId);
        AgentRuntimeApprovalSideEffectCheckpoint sideEffectCheckpoint = AgentRuntimeApprovalSideEffectCheckpoint.from(
                new AgentRuntimeSideEffectCheckpointDetails(
                        capability,
                        decision,
                        state,
                        taskId
                ).toMap(checkpointId, requestedAt)
        );
        Map<String, Object> provenance = new AgentRuntimeApprovalProvenanceDetails(
                capability,
                decision,
                state,
                taskId
        ).toMap(requestedActionId, requestedAt);
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("source", "agent-runtime");
        context.put("sideEffectBlocked", true);
        context.put("sideEffectCheckpointPersisted", true);
        context.put("sideEffectCheckpointId", sideEffectCheckpoint.checkpointId());
        context.put("sideEffectCheckpoint", sideEffectCheckpoint.values());
        context.put("approvalScope", provenance.get("approvalScope"));
        context.put("approvalProvenance", provenance);
        if (taskId != null) {
            context.put("taskId", taskId.toString());
        }
        if (state != null && state.request() != null && state.request().sessionId() != null) {
            context.put("sessionId", state.request().sessionId().toString());
        }
        if (decision != null) {
            AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
            context.put("decisionType", decision.type() == null ? "" : decision.type().name());
            context.put("target", AgentRuntimeApprovalContextValues.stringValueOrEmpty(decision.target()));
            context.put("rationale", AgentRuntimeApprovalContextValues.stringValueOrEmpty(decision.rationale()));
            context.put("argumentKeys", arguments.keys());
        }
        if (capability != null) {
            context.put("capabilityName", capability.name());
            context.put("capabilityType", capability.type().name());
            context.put("requiresApproval", capability.requiresApproval());
            context.put("availability", capability.availability().status().name());
            context.put("tags", capability.tags());
        }
        context.put("resume", new AgentRuntimeApprovalResumePayload(
                capability,
                decision,
                state,
                taskId,
                sideEffectCheckpoint.values()
        ).toMap());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(context);
    }

    private UUID derivedId(String kind, UUID sourceId) {
        return UUID.nameUUIDFromBytes(
                ("agent-runtime-approval:" + kind + ":" + sourceId)
                        .getBytes(StandardCharsets.UTF_8));
    }
}
