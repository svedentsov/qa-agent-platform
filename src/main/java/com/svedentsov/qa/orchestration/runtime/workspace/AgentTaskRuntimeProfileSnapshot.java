package com.svedentsov.qa.orchestration.runtime.workspace;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;

import java.util.List;
import java.util.Map;

/**
 * Хранит компактный набор данных Agent Task Runtime Profile Snapshot, передаваемый внутри контура рабочих областей agent runtime.
 */
public record AgentTaskRuntimeProfileSnapshot(
        String runtimeModeId,
        String fingerprint,
        String selectedBy,
        String displayName,
        List<String> allowedAgentIds,
        List<String> allowedCapabilityTypes,
        Map<String, Object> approval,
        Map<String, Object> mutations,
        Map<String, Object> testing,
        Map<String, Object> raw
) {
    public AgentTaskRuntimeProfileSnapshot {
        allowedAgentIds = List.copyOf(allowedAgentIds == null ? List.of() : allowedAgentIds);
        allowedCapabilityTypes = List.copyOf(allowedCapabilityTypes == null ? List.of() : allowedCapabilityTypes);
        approval = AgentRuntimeImmutableMaps.copyNestedNullableValues(approval);
        mutations = AgentRuntimeImmutableMaps.copyNestedNullableValues(mutations);
        testing = AgentRuntimeImmutableMaps.copyNestedNullableValues(testing);
        raw = AgentRuntimeImmutableMaps.copyNestedNullableValues(raw);
    }
}
