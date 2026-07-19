package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.config.OrchestrationEffectiveConfiguration;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.api.AgentRuntimeDiagnosticsResponse;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalogService;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeResolution;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeResolver;
import com.svedentsov.qa.shared.security.RequestIdentity;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Собирает диагностику агентской среды для UI и ручной проверки агентского режима.
 *
 * <p>Ответ объединяет feature flags, budget limits, isolation envelope,
 * каталог возможностей и признаки устойчивости, не запуская сам агентский цикл.</p>
 */
@Service
@RequiredArgsConstructor
public class AgentRuntimeDiagnosticsService {

    private final AgentCapabilityCatalogService catalogService;
    private final AgentWorkflowProperties workflowProperties;
    private final AgentProjectInstructionBoundaryService projectInstructionBoundaryService;
    private final AgentSessionLifecycleService sessionLifecycleService;
    private final AgentRuntimeModeResolver runtimeModeResolver;
    private final OrchestrationEffectiveConfiguration effectiveConfiguration;

    public Mono<AgentRuntimeDiagnosticsResponse> diagnostics(CapabilityProfile profile, UUID sessionId) {
        return diagnostics(profile, sessionId, null);
    }

    public Mono<AgentRuntimeDiagnosticsResponse> diagnostics(CapabilityProfile profile, UUID sessionId, String runtimeModeId) {
        CapabilityProfile effectiveProfile = profile == null ? CapabilityProfile.AGENT : profile;
        return Mono.deferContextual(contextView -> {
            RequestIdentity identity = contextView.hasKey(RequestIdentity.CONTEXT_KEY)
                ? contextView.get(RequestIdentity.CONTEXT_KEY)
                : null;
            UniversalRequest request = syntheticRequest(sessionId, effectiveProfile);
            AgentRuntimeIsolationEnvelope isolation = AgentRuntimeIsolationEnvelope.from(request, identity);
            AgentRuntimeModeResolution modeResolution = runtimeModeResolver.resolve(
                request,
                isolation,
                runtimeModePayload(runtimeModeId)
            );
            AgentRuntimeIsolationEnvelope modeAwareIsolation = isolation.withRuntimeMode(modeResolution);
            AgentCapabilityCatalog catalog = catalogService.build(new AgentCapabilityCatalogRequest(
                modeAwareIsolation.capabilityProfile(),
                modeAwareIsolation,
                request.agentMentions(),
                modeResolution.effectiveMode()
            ));
            return Mono.just(new AgentRuntimeDiagnosticsResponse(
                flags(),
                limits(),
                modeAwareIsolation,
                catalog,
                AgentRuntimeDiagnosticsResponse.AgentRuntimeModeDiagnostics.from(modeResolution),
                stability(sessionId),
                effectiveConfiguration.fingerprint()
            ));
        });
    }

    public long invalidateCatalog() {
        return catalogService.invalidate();
    }

    private UniversalRequest syntheticRequest(UUID sessionId, CapabilityProfile profile) {
        return new UniversalRequest(
            null,
            sessionId,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            null,
            profile == CapabilityProfile.AGENT ? InteractionMode.AGENT : InteractionMode.CHAT
        );
    }

    private AgentRuntimeDiagnosticsResponse.AgentRuntimeFlags flags() {
        return new AgentRuntimeDiagnosticsResponse.AgentRuntimeFlags(
            workflowProperties.isEnabled(),
            workflowProperties.isAgentRuntimeV2Enabled(),
            workflowProperties.isSourceRegistryEnabled(),
            workflowProperties.isGroundedFinalGateEnabled(),
            workflowProperties.isRouteAgentModeFirst(),
            workflowProperties.isRuntimeLoopEnabled(),
            workflowProperties.isRuntimeModelPlannerEnabled(),
            workflowProperties.getRuntimePlannerCapability().name(),
            workflowProperties.isTrajectoryEnabled(),
            workflowProperties.isProgressiveDisclosureEnabled(),
            workflowProperties.isControlPlaneEnabled(),
            workflowProperties.isStrictSideEffectPreflight(),
            workflowProperties.isRuntimeModesEnabled(),
            workflowProperties.isRuntimeModesCustomConfigEnabled(),
            workflowProperties.isRuntimeModesCustomConfigAllowScopeExpansion(),
            workflowProperties.isRuntimeModesStrictEnforcement(),
            workflowProperties.getRuntimeModesConfigLocation(),
            workflowProperties.isEmitTrace()
        );
    }

    private AgentRuntimeDiagnosticsResponse.AgentRuntimeLimits limits() {
        return new AgentRuntimeDiagnosticsResponse.AgentRuntimeLimits(
            workflowProperties.getRuntimeMaxIterations(),
            workflowProperties.getRuntimeMaxAgentCalls(),
            workflowProperties.getRuntimeMaxDurationSeconds(),
            workflowProperties.getRuntimeMaxEstimatedTokens(),
            workflowProperties.getRuntimeCostProvider(),
            workflowProperties.getRuntimeCostCurrency(),
            workflowProperties.getRuntimeInputCostPer1kTokens(),
            workflowProperties.getRuntimeOutputCostPer1kTokens(),
            workflowProperties.getRuntimeMaxEstimatedCost(),
            workflowProperties.getRuntimeModelPricing() == null
                ? 0
                : workflowProperties.getRuntimeModelPricing().size(),
            workflowProperties.getAvailabilityCacheTtlSeconds()
        );
    }

    private AgentRuntimeDiagnosticsResponse.AgentRuntimeStability stability(UUID sessionId) {
        AgentProjectInstructionBoundaryService.ProjectInstructionBoundary boundary =
            projectInstructionBoundaryService.inspectDefaultWorkspace();
        return new AgentRuntimeDiagnosticsResponse.AgentRuntimeStability(
            true,
            true,
            workflowProperties.isControlPlaneEnabled(),
            "FIFO_WITH_CONTROL_BYPASS_BASE",
            true,
            true,
            true,
            true,
            true,
            true,
            true,
            java.util.Map.of(
                "trustedRoot", boundary.trustedRoot(),
                "gitRootFound", boundary.gitRootFound(),
                "acceptedCount", boundary.accepted().size(),
                "rejectedCount", boundary.rejected().size(),
                "hasBlockedInstructions", boundary.hasBlockedInstructions()
            ),
            sessionLifecycleService.traceSummary(sessionId)
        );
    }

    private Map<String, Object> runtimeModePayload(String runtimeModeId) {
        if (runtimeModeId == null || runtimeModeId.isBlank()) {
            return Map.of();
        }
        return Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_ID_KEY, runtimeModeId.trim());
    }
}
