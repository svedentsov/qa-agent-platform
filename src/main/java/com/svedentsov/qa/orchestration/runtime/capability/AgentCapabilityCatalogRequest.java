package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.dto.AgentInvocationDto;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;

import java.util.List;

/**
 * Запрос на построение каталога возможностей с учетом профиля, изоляции и упоминаний агентов.
 */
public record AgentCapabilityCatalogRequest(
        CapabilityProfile profile,
        AgentRuntimeIsolationEnvelope isolationEnvelope,
        List<AgentInvocationDto> agentMentions,
        AgentRuntimeModeSpec runtimeMode
) {

    public AgentCapabilityCatalogRequest {
        profile = profile == null ? CapabilityProfile.AGENT : profile;
        agentMentions = List.copyOf(agentMentions == null ? List.of() : agentMentions);
    }

    public AgentCapabilityCatalogRequest(
            CapabilityProfile profile,
            AgentRuntimeIsolationEnvelope isolationEnvelope,
            List<AgentInvocationDto> agentMentions
    ) {
        this(profile, isolationEnvelope, agentMentions, null);
    }

    public AgentCapabilityCatalogRequest(CapabilityProfile profile, AgentRuntimeIsolationEnvelope isolationEnvelope) {
        this(profile, isolationEnvelope, List.of(), null);
    }
}
