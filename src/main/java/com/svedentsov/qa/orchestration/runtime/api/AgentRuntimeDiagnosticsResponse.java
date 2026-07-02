package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;

import java.util.Map;

/**
 * Снимок диагностического состояния агентского runtime для UI и smoke-проверок.
 *
 * <p>Ответ объединяет feature flags, лимиты, isolation envelope, каталог возможностей и stability
 * метаданные, чтобы клиент мог показать готовность агентской среды без запуска агентского сценария.</p>
 */
public record AgentRuntimeDiagnosticsResponse(
        AgentRuntimeFlags flags,
        AgentRuntimeLimits limits,
        AgentRuntimeIsolationEnvelope isolation,
        AgentCapabilityCatalog catalog,
        AgentRuntimeStability stability
) {

    public record AgentRuntimeFlags(
            boolean workflowEnabled,
            boolean routeAgentModeFirst,
            boolean runtimeLoopEnabled,
            boolean runtimeModelPlannerEnabled,
            String runtimePlannerCapability,
            boolean trajectoryEnabled,
            boolean progressiveDisclosureEnabled,
            boolean controlPlaneEnabled,
            boolean strictSideEffectPreflight,
            boolean emitTrace
    ) {
    }

    public record AgentRuntimeLimits(
            int runtimeMaxIterations,
            int runtimeMaxAgentCalls,
            int runtimeMaxDurationSeconds,
            int runtimeMaxEstimatedTokens,
            String runtimeCostProvider,
            String runtimeCostCurrency,
            double runtimeInputCostPer1kTokens,
            double runtimeOutputCostPer1kTokens,
            double runtimeMaxEstimatedCost,
            int runtimeModelPricingCount,
            int availabilityCacheTtlSeconds
    ) {
    }

    public record AgentRuntimeStability(
            boolean projectInstructionBoundaryEnabled,
            boolean sessionLifecycleEnabled,
            boolean controlCommandBypassEnabled,
            String ordinaryTurnQueuePolicy,
            boolean gatewayEnvelopeRequired,
            boolean safePathValidatorEnabled,
            boolean approvalUnknownModeManualFallback,
            boolean redactionExpansionEnabled,
            boolean scheduledSkillRetentionRequired,
            boolean localEndpointNormalizationRequired,
            boolean liveProcessObservabilityEnabled,
            Map<String, Object> projectInstructionBoundary,
            Map<String, Object> sessionLifecycle
    ) {
        public AgentRuntimeStability {
            projectInstructionBoundary = AgentRuntimeImmutableMaps.copyNestedNullableValues(projectInstructionBoundary);
            sessionLifecycle = AgentRuntimeImmutableMaps.copyNestedNullableValues(sessionLifecycle);
        }
    }
}
