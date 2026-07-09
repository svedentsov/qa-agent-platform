package com.svedentsov.qa.orchestration.runtime.approval;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированная модель контрольной точки перед побочным эффектом, сохраняемой перед ожиданием подтверждения.
 *
 * <p>Контрольная точка описывает действие и возможность перед мутацией, но не хранит полную полезную нагрузку
 * или сырой результат. Она нужна для безопасного возобновления после подтверждения и для доказательства, что
 * побочный эффект был заблокирован до явного решения пользователя.</p>
 */
record AgentRuntimeSideEffectCheckpointDetails(
        AgentCapability capability,
        AgentRuntimeDecision decision,
        AgentRuntimeState state,
        UUID taskId
) {

    Map<String, Object> toMap() {
        Map<String, Object> checkpoint = new LinkedHashMap<>();
        checkpoint.put("checkpointId", UUID.randomUUID().toString());
        checkpoint.put("checkpointType", "pre_side_effect");
        checkpoint.put("storage", "pending_approvals.context");
        checkpoint.put("persistedBeforeMutation", true);
        checkpoint.put("mutationsBlockedUntilApproval", true);
        checkpoint.put("payloadRedacted", true);
        checkpoint.put("createdAt", Instant.now().toString());
        if (taskId != null) {
            checkpoint.put("taskId", taskId.toString());
        }
        if (state != null && state.request() != null && state.request().sessionId() != null) {
            checkpoint.put("sessionId", state.request().sessionId().toString());
        }
        if (decision != null) {
            checkpoint.put("decisionType", AgentRuntimeApprovalContextValues.decisionType(decision));
            checkpoint.put("target", AgentRuntimeRedactor.redactText(AgentRuntimeApprovalContextValues.target(decision)));
            checkpoint.put("argumentKeys", AgentRuntimeRedactor.redactValue(
                    "argumentKeys",
                    AgentRuntimeApprovalContextValues.argumentKeys(decision)
            ));
        }
        if (capability != null) {
            checkpoint.put("capabilityName", AgentRuntimeRedactor.redactText(capability.name()));
            checkpoint.put("capabilityType", capability.type().name());
            checkpoint.put("requiresApproval", capability.requiresApproval());
        }
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(checkpoint);
    }
}
