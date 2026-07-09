package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import org.springframework.lang.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали выполнения возможности после подтверждения.
 *
 * <p>Сохраняет базовые детали исходного наблюдения, добавляет факт подтверждения и
 * безопасные признаки контрольной точки побочного эффекта без раскрытия сырой полезной нагрузки.</p>
 */
public final record AgentRuntimeApprovalExecutionDetails(
        Map<String, Object> baseDetails,
        @Nullable String approvalId,
        Map<String, Object> sideEffectCheckpoint,
        @Nullable Object contextCheckpointId,
        @Nullable Object contextCheckpointSource
) {

    public AgentRuntimeApprovalExecutionDetails {
        baseDetails = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(baseDetails)
        );
        approvalId = emptyToNull(AgentRuntimeRedactor.redactText(approvalId));
        sideEffectCheckpoint = AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(sideEffectCheckpoint)
        );
        contextCheckpointId = AgentRuntimeRedactor.redactValue(contextCheckpointId);
        contextCheckpointSource = AgentRuntimeRedactor.redactValue(contextCheckpointSource);
    }

    public static AgentRuntimeApprovalExecutionDetails from(
            AgentRuntimeObservation observation,
            @Nullable String approvalId,
            AgentRuntimeState state
    ) {
        return new AgentRuntimeApprovalExecutionDetails(
                observation == null ? Map.of() : observation.details(),
                emptyToNull(approvalId),
                sideEffectCheckpoint(state),
                contextPayloadValue(state, "sideEffectCheckpointId"),
                contextPayloadValue(state, "sideEffectCheckpointSource")
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>(baseDetails);
        details.put("approvalSatisfied", true);
        putIfPresent(details, "approvalId", approvalId);
        addSideEffectCheckpointDetails(details);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private void addSideEffectCheckpointDetails(Map<String, Object> details) {
        if (sideEffectCheckpoint.isEmpty()) {
            details.put("sideEffectCheckpointPersisted", false);
            return;
        }
        details.put("sideEffectCheckpointPersisted", true);
        details.put("sideEffectCheckpointBeforeMutation", AgentRuntimeDecisionArgumentsSnapshot.booleanValueOf(sideEffectCheckpoint.get("persistedBeforeMutation")));
        details.put("sideEffectCheckpointPayloadRedacted", AgentRuntimeDecisionArgumentsSnapshot.booleanValueOf(sideEffectCheckpoint.get("payloadRedacted")));
        putIfPresent(details, "sideEffectCheckpointId", emptyToNull(AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(sideEffectCheckpoint.get("checkpointId")),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(contextCheckpointId)
        )));
        putIfPresent(details, "sideEffectCheckpointSource", emptyToNull(AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(sideEffectCheckpoint.get("storage")),
                AgentRuntimeDecisionArgumentsSnapshot.stringValueOrNull(contextCheckpointSource),
                "pending_approvals.context"
        )));
    }

    private static Map<String, Object> sideEffectCheckpoint(AgentRuntimeState state) {
        Object raw = contextPayloadValue(state, "sideEffectCheckpoint");
        if (raw instanceof Map<?, ?> map) {
            return AgentRuntimeImmutableMaps.copyNestedNullableValues(AgentRuntimeImmutableMaps.copyStringKeys(map));
        }
        return Map.of();
    }

    private static Object contextPayloadValue(AgentRuntimeState state, String key) {
        if (state == null || state.context() == null || state.context().payload() == null || key == null) {
            return null;
        }
        return state.context().payload().get(key);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

}
