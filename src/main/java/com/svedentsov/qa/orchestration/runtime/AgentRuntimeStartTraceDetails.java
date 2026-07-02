package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Типизированные детали стартового события трассы агентской среды.
 *
 * <p>Класс фиксирует внешний JSON-контракт события {@code agent_runtime_started}
 * и убирает ручную сборку карты из {@link AgentRuntimeService}. Опциональные
 * вложенные секции добавляются только когда соответствующий контекст агентской среды
 * действительно был рассчитан для текущего хода.</p>
 */
record AgentRuntimeStartTraceDetails(
        String taskId,
        long catalogGeneration,
        String catalogProfile,
        String toolsetFingerprint,
        Map<String, Object> toolsetSnapshot,
        int visibleCapabilities,
        int deferrableCapabilities,
        Map<String, Object> promptBoundaryPolicy,
        Map<String, Object> projectInstructionBoundary,
        Map<String, Object> runtimeBudget,
        Map<String, Object> agentContextReferences,
        Map<String, Object> agentVerificationEvidence
) {

    AgentRuntimeStartTraceDetails {
        taskId = AgentRuntimeRedactor.redactText(taskId == null ? "" : taskId);
        catalogProfile = AgentRuntimeRedactor.redactText(catalogProfile == null ? "" : catalogProfile);
        toolsetFingerprint = AgentRuntimeRedactor.redactText(toolsetFingerprint == null ? "" : toolsetFingerprint);
        toolsetSnapshot = redactNullableMapOrNull(toolsetSnapshot);
        promptBoundaryPolicy = redactNullableMapOrNull(promptBoundaryPolicy);
        projectInstructionBoundary = redactNullableMapOrNull(projectInstructionBoundary);
        runtimeBudget = redactNullableMapOrNull(runtimeBudget);
        agentContextReferences = redactNullableMapOrNull(agentContextReferences);
        agentVerificationEvidence = redactNullableMapOrNull(agentVerificationEvidence);
    }

    static AgentRuntimeStartTraceDetails from(
            UUID taskId,
            AgentCapabilityCatalog catalog,
            AgentRuntimePromptBoundaryPolicy promptBoundaryPolicy,
            AgentProjectInstructionBoundaryService.ProjectInstructionBoundary projectInstructionBoundary,
            AgentRuntimeBudget runtimeBudget,
            AgentContextReferences agentContextReferences,
            AgentVerificationEvidence agentVerificationEvidence
    ) {
        return new AgentRuntimeStartTraceDetails(
                taskId == null ? "" : taskId.toString(),
                catalog == null ? 0 : catalog.generation(),
                catalog == null ? "" : catalog.profile().name(),
                catalog == null ? "" : catalog.toolsetFingerprint(),
                catalog == null ? null : catalog.toolsetSnapshot().traceSummary(),
                catalog == null ? 0 : catalog.visible().size(),
                catalog == null ? 0 : catalog.deferrable().size(),
                promptBoundaryPolicy == null ? null : promptBoundaryPolicy.traceSummary(),
                projectInstructionBoundary == null ? null : AgentProjectInstructionBoundaryTraceDetails
                        .from(projectInstructionBoundary)
                        .toMap(),
                runtimeBudget == null ? null : runtimeBudget.traceSummary(),
                agentContextReferences == null ? null : agentContextReferences.toTraceDetails(),
                agentVerificationEvidence == null ? null : agentVerificationEvidence.toTraceDetails()
        );
    }

    Map<String, Object> toMap() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("taskId", taskId);
        details.put("catalogGeneration", catalogGeneration);
        details.put("catalogProfile", catalogProfile);
        details.put("toolsetFingerprint", toolsetFingerprint);
        details.put("toolsetSnapshot", toolsetSnapshot);
        details.put("visibleCapabilities", visibleCapabilities);
        details.put("deferrableCapabilities", deferrableCapabilities);
        putIfPresent(details, "promptBoundaryPolicy", promptBoundaryPolicy);
        putIfPresent(details, "projectInstructionBoundary", projectInstructionBoundary);
        putIfPresent(details, "runtimeBudget", runtimeBudget);
        putIfPresent(details, "agentContextReferences", agentContextReferences);
        putIfPresent(details, "agentVerificationEvidence", agentVerificationEvidence);
        return AgentRuntimeImmutableMaps.copyNestedNullableValues(details);
    }

    private static void putIfPresent(Map<String, Object> details, String key, Map<String, Object> value) {
        if (value != null) {
            details.put(key, value);
        }
    }

    private static Map<String, Object> redactNullableMapOrNull(Map<String, Object> value) {
        return value == null ? null : AgentRuntimeRedactor.redactNullableMap(
                AgentRuntimeImmutableMaps.copyNestedNullableValues(value)
        );
    }

}
