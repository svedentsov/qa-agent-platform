package com.svedentsov.qa.orchestration.runtime.mode;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.DefaultResourceLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeModeRegistryTest {

    private final AgentRuntimeModeRegistry registry = new AgentRuntimeModeRegistry();
    private final AgentRuntimeModeFingerprintService fingerprintService = new AgentRuntimeModeFingerprintService();
    @TempDir
    Path tempDir;

    @Test
    void mapsCompatibilityProfilesToBuiltInModes() {
        assertThat(registry.defaultForProfile(CapabilityProfile.CHAT).id())
                .isEqualTo(AgentRuntimeModeRegistry.CHAT_READONLY);
        assertThat(registry.defaultForProfile(CapabilityProfile.AGENT).id())
                .isEqualTo(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        assertThat(registry.defaultForProfile(CapabilityProfile.TASK_WORKER).id())
                .isEqualTo(AgentRuntimeModeRegistry.TASK_WORKER);
        assertThat(registry.defaultForProfile(CapabilityProfile.WEBHOOK_SAFE).id())
                .isEqualTo(AgentRuntimeModeRegistry.WEBHOOK_SAFE);
        assertThat(registry.defaultForProfile(CapabilityProfile.CI_CD).id())
                .isEqualTo(AgentRuntimeModeRegistry.CI_CD_SAFE);
    }

    @Test
    void agentDefaultKeepsLegacyDecisionSurface() {
        AgentRuntimeModeSpec spec = registry.required(AgentRuntimeModeRegistry.AGENT_DEFAULT);

        assertThat(spec.decisions().allowedDecisionTypes())
                .containsExactlyInAnyOrderElementsOf(EnumSet.allOf(AgentRuntimeDecisionType.class));
        assertThat(spec.capabilities().allowCustomAgents()).isTrue();
        assertThat(spec.capabilities().allowPipelines()).isTrue();
        assertThat(spec.mutations().allowMemoryProposals()).isTrue();
        assertThat(spec.mutations().allowDirectMemoryMutation()).isFalse();
    }

    @Test
    void safeModesDenySideEffectsByDefault() {
        AgentRuntimeModeSpec chat = registry.required(AgentRuntimeModeRegistry.CHAT_READONLY);
        AgentRuntimeModeSpec webhook = registry.required(AgentRuntimeModeRegistry.WEBHOOK_SAFE);
        AgentRuntimeModeSpec architect = registry.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);

        assertThat(chat.capabilities().allowWriteScopes()).isFalse();
        assertThat(chat.delegation().enabled()).isFalse();
        assertThat(webhook.capabilities().allowExternalIntegrations()).isFalse();
        assertThat(webhook.mutations().allowMemoryProposals()).isFalse();
        assertThat(architect.capabilities().allowPipelines()).isFalse();
        assertThat(architect.delegation().maxParallelDelegations()).isEqualTo(3);
    }

    @Test
    void postRunReviewerIsReservedAndProposalOnly() {
        AgentRuntimeModeSpec spec = registry.required(AgentRuntimeModeRegistry.POST_RUN_REVIEWER);

        assertThat(registry.isReservedForInternalSource(AgentRuntimeModeRegistry.POST_RUN_REVIEWER)).isTrue();
        assertThat(spec.persona().readOnlyByDefault()).isTrue();
        assertThat(spec.decisions().allowedDecisionTypes())
                .containsExactlyInAnyOrder(
                        AgentRuntimeDecisionType.FINAL_ANSWER,
                        AgentRuntimeDecisionType.MEMORY_PROPOSE,
                        AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE
                );
        assertThat(spec.decisions().allows(AgentRuntimeDecisionType.CALL_AGENT)).isFalse();
        assertThat(spec.capabilities().allowCustomAgents()).isFalse();
        assertThat(spec.capabilities().allowPipelines()).isFalse();
        assertThat(spec.capabilities().allowExternalIntegrations()).isFalse();
        assertThat(spec.capabilities().allowWriteScopes()).isFalse();
        assertThat(spec.capabilities().allowAdminRisk()).isFalse();
        assertThat(spec.delegation().enabled()).isFalse();
        assertThat(spec.mutations().allowMemoryProposals()).isTrue();
        assertThat(spec.mutations().allowSkillUpdateProposals()).isTrue();
        assertThat(spec.mutations().allowDirectMemoryMutation()).isFalse();
        assertThat(spec.taskBoard().allowComplete()).isFalse();
    }

    @Test
    void fingerprintsAreStableAndModeSpecific() {
        AgentRuntimeModeSpec agent = registry.required(AgentRuntimeModeRegistry.AGENT_DEFAULT);
        AgentRuntimeModeSpec architect = registry.required(AgentRuntimeModeRegistry.ARCHITECT_PLAN);

        assertThat(fingerprintService.fingerprint(agent))
                .isEqualTo(fingerprintService.fingerprint(registry.required(AgentRuntimeModeRegistry.AGENT_DEFAULT)))
                .startsWith("mode_");
        assertThat(fingerprintService.fingerprint(agent))
                .isNotEqualTo(fingerprintService.fingerprint(architect));
    }

    @Test
    void loadsCustomModeFromYamlAsRestrictiveOverlay() throws Exception {
        Path yaml = tempDir.resolve("runtime-modes.yml");
        Files.writeString(yaml, """
                modes:
                  - id: custom_architect_readonly
                    basedOn: ARCHITECT_PLAN
                    displayName: Custom Architect Readonly
                    description: Narrow planning mode from YAML
                    allowedDecisions:
                      - FINAL_ANSWER
                      - CALL_RAG
                    capabilities:
                      allowedTypes:
                        - RUNTIME_ACTION
                        - RAG
                      allowPipelines: false
                      allowExternalIntegrations: false
                      allowWriteScopes: false
                    metadata:
                      owner: qa-platform
                """);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModesCustomConfigEnabled(true);
        properties.setRuntimeModesConfigLocation(yaml.toUri().toString());

        AgentRuntimeModeRegistry configured = new AgentRuntimeModeRegistry(properties, new DefaultResourceLoader());
        AgentRuntimeModeSpec custom = configured.required("CUSTOM_ARCHITECT_READONLY");

        assertThat(custom.displayName()).isEqualTo("Custom Architect Readonly");
        assertThat(custom.decisions().allows(AgentRuntimeDecisionType.FINAL_ANSWER)).isTrue();
        assertThat(custom.decisions().allows(AgentRuntimeDecisionType.CALL_AGENT)).isFalse();
        assertThat(custom.capabilities().allowWriteScopes()).isFalse();
        assertThat(custom.capabilities().allowedTypes())
                .containsExactlyInAnyOrder(
                        com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType.RUNTIME_ACTION,
                        com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityType.RAG
                );
        assertThat(custom.metadata())
                .containsEntry("customMode", true)
                .containsEntry("basedOn", AgentRuntimeModeRegistry.ARCHITECT_PLAN)
                .containsEntry("owner", "qa-platform");
    }

    @Test
    void rejectsCustomModeThatExpandsWriteScopeWithoutRolloutFlag() throws Exception {
        Path yaml = tempDir.resolve("unsafe-runtime-modes.yml");
        Files.writeString(yaml, """
                modes:
                  UNSAFE_CHAT:
                    basedOn: CHAT_READONLY
                    capabilities:
                      allowWriteScopes: true
                """);
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModesCustomConfigEnabled(true);
        properties.setRuntimeModesConfigLocation(yaml.toUri().toString());

        assertThatThrownBy(() -> new AgentRuntimeModeRegistry(properties, new DefaultResourceLoader()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("allowWriteScopes");
    }
}
