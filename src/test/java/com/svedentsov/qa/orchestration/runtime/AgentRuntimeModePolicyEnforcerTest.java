package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapability;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType;
import com.svedentsov.qa.orchestration.runtime.capability.CapabilityAvailability;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeRegistry;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeSpec;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeModePolicyEnforcerTest {

    private final AgentRuntimeModePolicyEnforcer enforcer = new AgentRuntimeModePolicyEnforcer();
    private final AgentRuntimeModeRegistry modes = new AgentRuntimeModeRegistry();

    @Test
    void rejectsDecisionTypeOutsideModePolicy() {
        AgentRuntimeModeSpec mode = modes.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentRuntimeState state = state(catalogWithMode(mode, List.of(agent("architecture-review-synthesizer"))));

        Optional<AgentRuntimeObservation> failure = enforcer.validate(
                AgentRuntimeDecision.callPipeline("developer-pipeline", Map.of("query", "run pipeline"), "bypass"),
                state
        );

        assertThat(failure).isPresent();
        assertThat(failure.get().status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(failure.get().details())
                .containsEntry("status", "DENIED_BY_MODE")
                .containsEntry("reason", "DECISION_TYPE_NOT_ALLOWED")
                .containsEntry("modeId", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                .containsEntry("decisionType", AgentRuntimeDecisionType.CALL_PIPELINE.name())
                .containsEntry("target", "developer-pipeline");
        assertThat(failure.get().details().get("modeFingerprint").toString()).startsWith("mode_");
    }

    @Test
    void rejectsTargetOutsideModeFilteredCatalog() {
        AgentRuntimeModeSpec mode = modes.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentRuntimeState state = state(catalogWithMode(mode, List.of(agent("architecture-review-synthesizer"))));

        Optional<AgentRuntimeObservation> failure = enforcer.validate(
                AgentRuntimeDecision.callAgent("autonomous-developer", Map.of("query", "commit fix"), "target hidden"),
                state
        );

        assertThat(failure).isPresent();
        assertThat(failure.get().details())
                .containsEntry("status", "DENIED_BY_MODE")
                .containsEntry("reason", "TARGET_NOT_AVAILABLE_IN_MODE_CATALOG")
                .containsEntry("modeId", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                .containsEntry("decisionType", AgentRuntimeDecisionType.CALL_AGENT.name())
                .containsEntry("target", "autonomous-developer");
    }

    @Test
    void preservesTerminalAnswerMarkerWhenExplicitDecisionIsDeniedByMode() {
        AgentRuntimeModeSpec mode = modes.required(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        AgentRuntimeState state = state(catalogWithMode(mode, List.of()));

        Optional<AgentRuntimeObservation> failure = enforcer.validate(
                AgentRuntimeDecision.skillView(
                        "skill:missing",
                        Map.of(
                                "target", "skill:missing",
                                "terminalAnswer", true,
                                "terminalFailureReason", "EXPLICIT_SKILL_VIEW_FAILURE"
                        ),
                        "explicit skill view"
                ),
                state
        );

        assertThat(failure).isPresent();
        assertThat(failure.get().details())
                .containsEntry("status", "DENIED_BY_MODE")
                .containsEntry("reason", "TARGET_NOT_AVAILABLE_IN_MODE_CATALOG")
                .containsEntry("terminalAnswer", true)
                .containsEntry("terminalAnswerReason", "EXPLICIT_SKILL_VIEW_FAILURE");
    }

    @Test
    void allowsPermittedDecisionAgainstVisibleTarget() {
        AgentRuntimeModeSpec mode = modes.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentRuntimeState state = state(catalogWithMode(mode, List.of(agent("architecture-review-synthesizer"))));

        Optional<AgentRuntimeObservation> failure = enforcer.validate(
                AgentRuntimeDecision.callAgent("architecture-review-synthesizer", Map.of("query", "review"), "visible target"),
                state
        );

        assertThat(failure).isEmpty();
    }

    @Test
    void strictEnforcementFlagCanDisableRuntimeDenyAtExecutorBoundary() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModesStrictEnforcement(false);
        AgentRuntimeModePolicyEnforcer relaxedEnforcer = new AgentRuntimeModePolicyEnforcer(properties);
        AgentRuntimeModeSpec mode = modes.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentRuntimeState state = state(catalogWithMode(mode, List.of(agent("architecture-review-synthesizer"))));

        Optional<AgentRuntimeObservation> failure = relaxedEnforcer.validate(
                AgentRuntimeDecision.callPipeline("developer-pipeline", Map.of("query", "run pipeline"), "shadow rollout"),
                state
        );

        assertThat(failure).isEmpty();
    }

    @Test
    void recordsDeniedRuntimeModeMetric() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AgentRuntimeModePolicyEnforcer meteredEnforcer = new AgentRuntimeModePolicyEnforcer(
                new AgentWorkflowProperties(),
                new AgentRuntimeModeMetrics(meterRegistry)
        );
        AgentRuntimeModeSpec mode = modes.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        AgentRuntimeState state = state(catalogWithMode(mode, List.of(agent("architecture-review-synthesizer"))));

        meteredEnforcer.validate(
                AgentRuntimeDecision.callPipeline("developer-pipeline", Map.of("query", "run pipeline"), "blocked"),
                state
        );

        assertThat(meterRegistry.get("agent_runtime_mode_denied_total")
                .tag("mode", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                .tag("decision", AgentRuntimeDecisionType.CALL_PIPELINE.name())
                .tag("reason", "DECISION_TYPE_NOT_ALLOWED")
                .counter()
                .count()).isEqualTo(1.0);
    }

    private AgentRuntimeState state(AgentCapabilityCatalog catalog) {
        UniversalRequest request = new UniversalRequest(
                "Plan architecture",
                UUID.randomUUID(),
                null,
                null,
                List.of(),
                null,
                null,
                null,
                null,
                null,
                List.of(),
                null,
                InteractionMode.AGENT
        );
        return new AgentRuntimeState(request, new AgentContext(Map.of("query", request.query())), catalog, List.of(), 0);
    }

    private AgentCapabilityCatalog catalogWithMode(AgentRuntimeModeSpec mode, List<AgentCapability> visible) {
        return new AgentCapabilityCatalog(
                7,
                mode.compatibilityProfile(),
                Instant.now(),
                visible,
                List.of(),
                null,
                mode
        );
    }

    private AgentCapability agent(String name) {
        return new AgentCapability(
                name,
                AgentCapabilityType.SYSTEM_AGENT,
                "Agent",
                CapabilityProfile.AGENT,
                true,
                false,
                false,
                CapabilityAvailability.available(),
                Map.of(),
                List.of()
        );
    }
}
