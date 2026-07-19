package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationSnapshot;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель вложенной полезной нагрузки возобновления, которая сохраняется в контексте подтверждения.
 */
record AgentRuntimeApprovalResumePayload(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId,
        Map<String, Object> sideEffectCheckpoint
) {

    AgentRuntimeApprovalResumePayload {
        sideEffectCheckpoint = AgentRuntimeApprovalSideEffectCheckpoint.from(sideEffectCheckpoint).values();
    }

    Map<String, Object> toMap() {
        Map<String, Object> resume = new LinkedHashMap<>();
        AgentRuntimeApprovalSideEffectCheckpoint checkpoint = AgentRuntimeApprovalSideEffectCheckpoint.from(sideEffectCheckpoint);
        if (checkpoint.present()) {
            resume.put("sideEffectCheckpointPersisted", true);
            resume.put("sideEffectCheckpointId", checkpoint.checkpointId());
            resume.put("sideEffectCheckpoint", checkpoint.values());
        }
        if (decision != null) {
            AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
            resume.put("decisionType", decision.type() == null ? "" : decision.type().name());
            resume.put("target", AgentRuntimeApprovalContextValues.stringValueOrEmpty(decision.target()));
            resume.put("arguments", arguments.values());
            resume.put("rationale", AgentRuntimeApprovalContextValues.stringValueOrEmpty(decision.rationale()));
        }
        if (capability != null) {
            resume.put("capabilityName", capability.name());
            resume.put("capabilityType", capability.type().name());
            resume.put("description", capability.description());
            resume.put("profile", capability.profile().name());
            resume.put("coreVisible", capability.coreVisible());
            resume.put("deferrable", capability.deferrable());
            resume.put("requiresApproval", capability.requiresApproval());
            resume.put("metadata", capability.metadata());
            resume.put("tags", capability.tags());
        }
        if (taskId != null) {
            resume.put("taskId", taskId.toString());
        }
        if (state != null && state.request() != null) {
            resume.put("query", AgentRuntimeApprovalContextValues.stringValueOrEmpty(state.request().query()));
            resume.put("modelName", AgentRuntimeApprovalContextValues.stringValueOrEmpty(state.request().modelName()));
            if (state.request().sessionId() != null) {
                resume.put("sessionId", state.request().sessionId().toString());
            }
            if (state.request().mode() != null) {
                resume.put("mode", state.request().mode().name());
            }
        }
        if (state != null && state.context() != null && state.context().traceId() != null) {
            resume.put("traceId", state.context().traceId());
        }
        AgentRuntimeCorrelationIds correlationIds = state == null
                ? null
                : AgentRuntimeCorrelationIds.from(state.context());
        if (correlationIds != null) {
            resume.put(
                    "runtimeCorrelation",
                    AgentRuntimeCorrelationSnapshot.from(correlationIds).toMap()
            );
        }
        AgentRuntimeApprovalRuntimeContext runtimeContext = AgentRuntimeApprovalRuntimeContext.from(state);
        if (!runtimeContext.isEmpty()) {
            resume.put("runtimeContext", runtimeContext.toMap());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(resume);
    }
}
