package com.svedentsov.qa.orchestration.runtime.bootstrap;

import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.orchestration.runtime.contextpacket.AgentContextPacketScopeLimiter;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

@Component
public class AgentRuntimeCapabilitySnapshotProvider {
    private final AgentCapabilityCatalogService catalogService;

    public AgentRuntimeCapabilitySnapshotProvider(AgentCapabilityCatalogService catalogService) {
        this.catalogService = Objects.requireNonNull(catalogService, "catalogService");
    }

    public AgentCapabilityCatalog fresh(UniversalRequest request, com.svedentsov.qa.agent.AgentContext context) {
        AgentCapabilityCatalog catalog = catalogService.build(new AgentCapabilityCatalogRequest(
                profile(request, context),
                isolationEnvelope(context),
                request == null ? List.of() : request.agentMentions(),
                runtimeMode(context)
        ));
        return AgentContextPacketScopeLimiter.limitCatalog(catalog, context);
    }

    public AgentCapabilityCatalog recovery(UniversalRequest request, CapabilityProfile profile) {
        return catalogService.build(new AgentCapabilityCatalogRequest(
                Objects.requireNonNull(profile, "profile"),
                null,
                request == null ? List.of() : request.agentMentions()
        ));
    }

    private CapabilityProfile profile(UniversalRequest request, com.svedentsov.qa.agent.AgentContext context) {
        if (context != null) {
            Object raw = context.payload().get(AgentTurnContextBuilder.CAPABILITY_PROFILE_KEY);
            if (raw instanceof CapabilityProfile value) return value;
            if (raw instanceof String value && !value.isBlank()) {
                try { return CapabilityProfile.valueOf(value.trim()); }
                catch (IllegalArgumentException ignored) { return CapabilityProfile.from(request); }
            }
        }
        return CapabilityProfile.from(request);
    }

    private AgentRuntimeIsolationEnvelope isolationEnvelope(com.svedentsov.qa.agent.AgentContext context) {
        if (context == null) return null;
        Object raw = context.payload().get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        return raw instanceof AgentRuntimeIsolationEnvelope value ? value : null;
    }

    private AgentRuntimeModeSpec runtimeMode(com.svedentsov.qa.agent.AgentContext context) {
        if (context == null || context.payload() == null) return null;
        Object raw = context.payload().get(AgentTurnContextBuilder.RUNTIME_MODE_KEY);
        return raw instanceof AgentRuntimeModeSpec value ? value : null;
    }
}
