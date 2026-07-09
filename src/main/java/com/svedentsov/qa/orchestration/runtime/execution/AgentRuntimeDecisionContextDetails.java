package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeContextKeys;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Снимок решения планировщика, который передается во внутренний {@link com.svedentsov.qa.agent.AgentContext}.
 *
 * <p>Наружная полезная нагрузка остается основанной на {@code Map} ради совместимости с существующими агентами и JSON-границами,
 * но состав ключей больше не собирается вручную внутри {@link CapabilityExecutionEngine}.</p>
 */
public record AgentRuntimeDecisionContextDetails(
        String type,
        String target,
        String rationale,
        AgentRuntimeProviderToolCallMetadata providerToolCallMetadata
) {

    public AgentRuntimeDecisionContextDetails {
        providerToolCallMetadata = providerToolCallMetadata == null
                ? new AgentRuntimeProviderToolCallMetadata(false, null, null, null, null)
                : providerToolCallMetadata;
    }

    public static AgentRuntimeDecisionContextDetails from(AgentRuntimeDecision decision) {
        return new AgentRuntimeDecisionContextDetails(
                decision.type().name(),
                decision.target(),
                decision.rationale(),
                AgentRuntimeProviderToolCallMetadata.from(decision)
        );
    }

    public Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(AgentRuntimeContextKeys.TYPE, type);
        if (target != null) {
            details.put(AgentRuntimeContextKeys.TARGET, target);
        }
        if (rationale != null) {
            details.put(AgentRuntimeContextKeys.RATIONALE, rationale);
        }
        details.putAll(providerToolCallMetadata.toMap());
        return AgentRuntimeImmutableMaps.copyNullableValues(details);
    }
}
