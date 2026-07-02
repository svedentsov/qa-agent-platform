package com.svedentsov.qa.orchestration.runtime.capability;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Типизированная сводка трассы каталога возможностей.
 */
record AgentCapabilityCatalogTraceSummary(
        long generation,
        CapabilityProfile profile,
        Instant builtAt,
        int visibleCapabilities,
        int deferrableCapabilities,
        String toolsetFingerprint,
        Map<String, Object> toolsetSnapshot
) {

    AgentCapabilityCatalogTraceSummary {
        profile = profile == null ? CapabilityProfile.AGENT : profile;
        builtAt = builtAt == null ? Instant.now() : builtAt;
        toolsetFingerprint = AgentRuntimeRedactor.redactText(toolsetFingerprint);
        toolsetSnapshot = AgentRuntimeRedactor.redactNullableMap(toolsetSnapshot);
    }

    static AgentCapabilityCatalogTraceSummary from(AgentCapabilityCatalog catalog) {
        return new AgentCapabilityCatalogTraceSummary(
                catalog.generation(),
                catalog.profile(),
                catalog.builtAt(),
                catalog.visible().size(),
                catalog.deferrable().size(),
                catalog.toolsetFingerprint(),
                catalog.toolsetSnapshot().traceSummary()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("generation", generation);
        summary.put("profile", profile.name());
        summary.put("builtAt", builtAt.toString());
        summary.put("visibleCapabilities", visibleCapabilities);
        summary.put("deferrableCapabilities", deferrableCapabilities);
        summary.put("toolsetFingerprint", toolsetFingerprint);
        summary.put("toolsetSnapshot", toolsetSnapshot);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(summary);
    }
}
