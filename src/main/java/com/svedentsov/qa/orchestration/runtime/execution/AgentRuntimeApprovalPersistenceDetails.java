package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeApprovalContextPayload;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.agent.orchestration.model.PendingApproval;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Детали сохранения ожидающего подтверждения для наблюдения трассы.
 *
 * <p>Ветка успешного сохранения переносит безопасную информацию о происхождении из контекста подтверждения без
 * сырой полезной нагрузки. Деградировавшая ветка сохраняет прежний минимальный контракт ошибки сохранения.</p>
 */
public final record AgentRuntimeApprovalPersistenceDetails(
        PendingApproval approval,
        boolean approvalPersisted,
        boolean approvalPersistenceError,
        String errorType,
        String failureCode
) {

    public static AgentRuntimeApprovalPersistenceDetails persisted(PendingApproval approval) {
        return new AgentRuntimeApprovalPersistenceDetails(approval, true, false, null, null);
    }

    public static AgentRuntimeApprovalPersistenceDetails persistenceError(String errorType) {
        return persistenceError(errorType, null);
    }

    public static AgentRuntimeApprovalPersistenceDetails persistenceError(
            String errorType,
            String failureCode
    ) {
        return new AgentRuntimeApprovalPersistenceDetails(
                null,
                false,
                true,
                errorType,
                failureCode
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("approvalPersisted", approvalPersisted);
        if (approvalPersistenceError) {
            details.put("approvalPersistenceError", true);
            putIfPresent(details, "errorType", errorType);
            putIfPresent(details, "failureCode", failureCode);
            return AgentRuntimeImmutableMaps.copyNullableValues(details);
        }
        AgentRuntimeApprovalContextPayload context = AgentRuntimeApprovalContextPayload.lenient(approval);
        Map<String, Object> sideEffectCheckpoint = context.mapValue("sideEffectCheckpoint");
        Map<String, Object> provenance = context.mapValue("approvalProvenance");
        String approvalScope = AgentRuntimeDecisionArgumentsSnapshot.firstNonBlank(
                context.values().get("approvalScope"),
                provenance.get("approvalScope")
        );
        putIfPresent(details, "approvalScope", approvalScope == null ? "" : approvalScope);
        putIfPresent(details, "sideEffectCheckpointPersisted", context.values().get("sideEffectCheckpointPersisted"));
        putIfPresent(details, "sideEffectCheckpointId", context.values().get("sideEffectCheckpointId"));
        if (!sideEffectCheckpoint.isEmpty()) {
            putIfPresent(details, "sideEffectCheckpoint", sideEffectCheckpoint);
        }
        if (!provenance.isEmpty()) {
            putIfPresent(details, "approvalProvenance", provenance);
            putIfPresent(details, "diffPreview", provenance.get("diffPreview"));
            putIfPresent(details, "sensitivePathDecision", provenance.get("sensitivePathDecision"));
            putIfPresent(details, "requestedActionId", provenance.get("requestedActionId"));
            putIfPresent(details, "sourceSurface", provenance.get("sourceSurface"));
        }
        details.put("approvalRawPayloadIncluded", false);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, AgentRuntimeRedactor.redactValue(key, value));
        }
    }
}
