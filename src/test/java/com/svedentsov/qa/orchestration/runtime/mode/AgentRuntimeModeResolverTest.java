package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeModeResolverTest {

    private final AgentRuntimeModeResolver resolver = new AgentRuntimeModeResolver();

    @Test
    void resolvesExplicitUserModeWhenItIsKnownAndNotReserved() {
        AgentRuntimeModeResolution resolution = resolver.resolve(
                null,
                envelope(CapabilityProfile.AGENT, "universal"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, AgentRuntimeModeRegistry.ARCHITECT_PLAN)
        );

        assertThat(resolution.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        assertThat(resolution.selectedBy()).isEqualTo(AgentRuntimeModeSelectionSource.USER_REQUEST);
        assertThat(resolution.fallbackFrom()).isBlank();
        assertThat(resolution.fingerprint()).startsWith("mode_");
    }

    @Test
    void internalTaskWorkerProfileWinsOverRequestedMode() {
        AgentRuntimeModeResolution resolution = resolver.resolve(
                null,
                envelope(CapabilityProfile.TASK_WORKER, "task-board"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, AgentRuntimeModeRegistry.ARCHITECT_PLAN)
        );

        assertThat(resolution.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.TASK_WORKER);
        assertThat(resolution.selectedBy()).isEqualTo(AgentRuntimeModeSelectionSource.TASK_BOARD_ASSIGNMENT);
    }

    @Test
    void webhookSourceForcesWebhookSafeMode() {
        AgentRuntimeModeResolution resolution = resolver.resolve(
                null,
                envelope(CapabilityProfile.AGENT, "github-webhook"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, AgentRuntimeModeRegistry.AGENT_DEFAULT)
        );

        assertThat(resolution.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.WEBHOOK_SAFE);
        assertThat(resolution.selectedBy()).isEqualTo(AgentRuntimeModeSelectionSource.WEBHOOK_SOURCE);
    }

    @Test
    void unknownOrReservedRequestedModeFallsBackToProfileMode() {
        AgentRuntimeModeResolution unknown = resolver.resolve(
                null,
                envelope(CapabilityProfile.AGENT, "universal"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, "NO_SUCH_MODE")
        );
        AgentRuntimeModeResolution reserved = resolver.resolve(
                null,
                envelope(CapabilityProfile.AGENT, "universal"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, AgentRuntimeModeRegistry.WEBHOOK_SAFE)
        );
        AgentRuntimeModeResolution postRunReviewer = resolver.resolve(
                null,
                envelope(CapabilityProfile.AGENT, "universal"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, AgentRuntimeModeRegistry.POST_RUN_REVIEWER)
        );

        assertThat(unknown.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        assertThat(unknown.fallbackReason()).isEqualTo("UNKNOWN_RUNTIME_MODE");
        assertThat(reserved.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        assertThat(reserved.fallbackReason()).isEqualTo("MODE_RESERVED_FOR_INTERNAL_SOURCE");
        assertThat(postRunReviewer.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        assertThat(postRunReviewer.fallbackReason()).isEqualTo("MODE_RESERVED_FOR_INTERNAL_SOURCE");
    }

    @Test
    void disabledRuntimeModesFlagFallsBackToAgentDefaultWithoutStrictEnforcement() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModesEnabled(false);
        AgentRuntimeModeResolver disabledResolver = new AgentRuntimeModeResolver(
                new AgentRuntimeModeRegistry(),
                new AgentRuntimeModeFingerprintService(),
                properties
        );

        AgentRuntimeModeResolution resolution = disabledResolver.resolve(
                null,
                envelope(CapabilityProfile.AGENT, "universal"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, AgentRuntimeModeRegistry.ARCHITECT_PLAN)
        );

        assertThat(resolution.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        assertThat(resolution.selectedBy()).isEqualTo(AgentRuntimeModeSelectionSource.FEATURE_FLAG_DISABLED);
        assertThat(resolution.fallbackFrom()).isEqualTo(AgentRuntimeModeRegistry.ARCHITECT_PLAN);
        assertThat(resolution.fallbackReason()).isEqualTo("RUNTIME_MODES_DISABLED");
        assertThat(resolution.strictEnforcement()).isFalse();
    }

    @Test
    void disabledRuntimeModesFlagKeepsLegacyProfileDefault() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModesEnabled(false);
        AgentRuntimeModeResolver disabledResolver = new AgentRuntimeModeResolver(
                new AgentRuntimeModeRegistry(),
                new AgentRuntimeModeFingerprintService(),
                properties
        );

        AgentRuntimeModeResolution resolution = disabledResolver.resolve(
                null,
                envelope(CapabilityProfile.CHAT, "universal"),
                Map.of()
        );

        assertThat(resolution.effectiveMode().id()).isEqualTo(AgentRuntimeModeRegistry.CHAT_READONLY);
        assertThat(resolution.effectiveMode().compatibilityProfile()).isEqualTo(CapabilityProfile.CHAT);
        assertThat(resolution.selectedBy()).isEqualTo(AgentRuntimeModeSelectionSource.FEATURE_FLAG_DISABLED);
        assertThat(resolution.strictEnforcement()).isFalse();
    }

    @Test
    void recordsSelectedRuntimeModeMetric() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        AgentRuntimeModeResolver meteredResolver = new AgentRuntimeModeResolver(
                new AgentRuntimeModeRegistry(),
                new AgentRuntimeModeFingerprintService(),
                new AgentWorkflowProperties(),
                new AgentRuntimeModeMetrics(meterRegistry)
        );

        meteredResolver.resolve(
                null,
                envelope(CapabilityProfile.AGENT, "universal"),
                Map.of(AgentRuntimeModeResolver.REQUESTED_RUNTIME_MODE_KEY, AgentRuntimeModeRegistry.ARCHITECT_PLAN)
        );

        assertThat(meterRegistry.get("agent_runtime_mode_selected_total")
                .tag("mode", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                .tag("source", AgentRuntimeModeSelectionSource.USER_REQUEST.name())
                .tag("profile", CapabilityProfile.AGENT.name())
                .tag("strict", "true")
                .tag("fallback", "none")
                .counter()
                .count()).isEqualTo(1.0);
    }

    private static AgentRuntimeIsolationEnvelope envelope(CapabilityProfile profile, String source) {
        return new AgentRuntimeIsolationEnvelope(
                null,
                "user@example.test",
                "user-1",
                List.of("ROLE_USER"),
                List.of("AGENT_WORKFLOW_RUN"),
                "tenant-1",
                "project-1",
                List.of("tenant-1"),
                List.of("project-1"),
                InteractionMode.AGENT,
                profile,
                source
        );
    }
}
