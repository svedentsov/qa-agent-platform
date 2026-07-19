package com.svedentsov.qa.orchestration.runtime.api;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeImmutableMaps;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeResolution;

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
        AgentRuntimeModeDiagnostics runtimeMode,
        AgentRuntimeStability stability,
        String configurationFingerprint
) {

    public AgentRuntimeDiagnosticsResponse {
        configurationFingerprint = configurationFingerprint == null ? "" : configurationFingerprint.trim();
    }

    public AgentRuntimeDiagnosticsResponse(
            AgentRuntimeFlags flags,
            AgentRuntimeLimits limits,
            AgentRuntimeIsolationEnvelope isolation,
            AgentCapabilityCatalog catalog,
            AgentRuntimeModeDiagnostics runtimeMode,
            AgentRuntimeStability stability
    ) {
        this(flags, limits, isolation, catalog, runtimeMode, stability, "");
    }

    public AgentRuntimeDiagnosticsResponse(
            AgentRuntimeFlags flags,
            AgentRuntimeLimits limits,
            AgentRuntimeIsolationEnvelope isolation,
            AgentCapabilityCatalog catalog,
            AgentRuntimeStability stability
    ) {
        this(flags, limits, isolation, catalog, null, stability, "");
    }

    /**
     * Хранит компактный набор данных Agent Runtime Flags, передаваемый внутри контура HTTP API agent runtime.
     */
    public record AgentRuntimeFlags(
            boolean workflowEnabled,
            boolean agentRuntimeV2Enabled,
            boolean sourceRegistryEnabled,
            boolean groundedFinalGateEnabled,
            boolean routeAgentModeFirst,
            boolean runtimeLoopEnabled,
            boolean runtimeModelPlannerEnabled,
            String runtimePlannerCapability,
            boolean trajectoryEnabled,
            boolean progressiveDisclosureEnabled,
            boolean controlPlaneEnabled,
            boolean strictSideEffectPreflight,
            boolean runtimeModesEnabled,
            boolean runtimeModesCustomConfigEnabled,
            boolean runtimeModesCustomConfigAllowScopeExpansion,
            boolean runtimeModesStrictEnforcement,
            String runtimeModesConfigLocation,
            boolean emitTrace
    ) {
    }

    /**
     * Хранит компактный набор данных Agent Runtime Limits, передаваемый внутри контура HTTP API agent runtime.
     */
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

    /**
     * Read-only описание режима, выбранного серверным resolver для diagnostics snapshot.
     *
     * <p>UI может отображать эти поля и использовать их для фильтрации/объяснения trace, но не должен считать их
     * источником полномочий: enforcement остается на сервере, в resolver/catalog/executor слоях.</p>
     */
    public record AgentRuntimeModeDiagnostics(
            String requestedModeId,
            String runtimeModeId,
            String displayName,
            String capabilityProfile,
            String selectedBy,
            String fingerprint,
            String fallbackFrom,
            String fallbackReason,
            boolean strictEnforcement,
            Map<String, Object> policy
    ) {
        public AgentRuntimeModeDiagnostics {
            requestedModeId = safe(requestedModeId);
            runtimeModeId = safe(runtimeModeId);
            displayName = safe(displayName);
            capabilityProfile = safe(capabilityProfile);
            selectedBy = safe(selectedBy);
            fingerprint = safe(fingerprint);
            fallbackFrom = safe(fallbackFrom);
            fallbackReason = safe(fallbackReason);
            policy = AgentRuntimeImmutableMaps.copyNestedNullableValues(policy);
        }

        public static AgentRuntimeModeDiagnostics from(AgentRuntimeModeResolution resolution) {
            if (resolution == null) {
                return null;
            }
            return new AgentRuntimeModeDiagnostics(
                    resolution.requestedModeId(),
                    resolution.effectiveMode().id(),
                    resolution.effectiveMode().displayName(),
                    resolution.effectiveMode().compatibilityProfile().name(),
                    resolution.selectedBy().name(),
                    resolution.fingerprint(),
                    resolution.fallbackFrom(),
                    resolution.fallbackReason(),
                    resolution.strictEnforcement(),
                    resolution.effectiveMode().traceSummary(resolution.fingerprint())
            );
        }

        private static String safe(String value) {
            return value == null ? "" : value.trim();
        }
    }

    /**
     * Хранит компактный набор данных Agent Runtime Stability, передаваемый внутри контура HTTP API agent runtime.
     */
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
