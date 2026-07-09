package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Единый контракт режима исполнения агентской среды.
 *
 * <p>Mode spec связывает роль, разрешенные типы решений, область capabilities, approval,
 * delegation, mutation и trace policy. Объект является серверным источником истины для
 * текущего хода: модель может видеть краткое описание режима, но не может менять этот
 * контракт через prompt, memory, skill или tool output.</p>
 */
public record AgentRuntimeModeSpec(
    String id,
    String displayName,
    String description,
    CapabilityProfile compatibilityProfile,
    ModePersona persona,
    ModeDecisionPolicy decisions,
    ModeCapabilityPolicy capabilities,
    ModeApprovalPolicy approval,
    ModeDelegationPolicy delegation,
    ModeMutationPolicy mutations,
    ModeTaskBoardPolicy taskBoard,
    ModeTracePolicy trace,
    Map<String, Object> metadata
) {

    public AgentRuntimeModeSpec {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Нужно указать id режима агентской среды");
        }
        id = id.trim().toUpperCase(java.util.Locale.ROOT);
        displayName = clean(displayName, id);
        description = clean(description, "");
        compatibilityProfile = compatibilityProfile == null ? CapabilityProfile.AGENT : compatibilityProfile;
        persona = persona == null ? ModePersona.of(id, "", false) : persona;
        decisions = decisions == null ? ModeDecisionPolicy.allowAll() : decisions;
        capabilities = capabilities == null ? ModeCapabilityPolicy.unrestricted() : capabilities;
        approval = approval == null ? ModeApprovalPolicy.standardAgent() : approval;
        delegation = delegation == null ? ModeDelegationPolicy.disabled() : delegation;
        mutations = mutations == null ? ModeMutationPolicy.disabled() : mutations;
        taskBoard = taskBoard == null ? ModeTaskBoardPolicy.disabled() : taskBoard;
        trace = trace == null ? ModeTracePolicy.standard() : trace;
        metadata = AgentRuntimeImmutableMaps.copyNestedNullableValues(metadata);
    }

    public Map<String, Object> traceSummary(String fingerprint) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("id", id);
        details.put("displayName", displayName);
        details.put("compatibilityProfile", compatibilityProfile.name());
        details.put("fingerprint", fingerprint == null ? "" : fingerprint);
        details.put("readOnlyByDefault", persona.readOnlyByDefault());
        details.put("allowWriteScopes", capabilities.allowWriteScopes());
        details.put("allowExternalIntegrations", capabilities.allowExternalIntegrations());
        details.put("delegationEnabled", delegation.enabled());
        details.put("maxParallelDelegations", delegation.maxParallelDelegations());
        details.put("memoryProposalsAllowed", mutations.allowMemoryProposals());
        details.put("skillUpdateProposalsAllowed", mutations.allowSkillUpdateProposals());
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static String clean(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
