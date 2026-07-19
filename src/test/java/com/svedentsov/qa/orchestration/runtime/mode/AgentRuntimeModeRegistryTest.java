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
                        "RUNTIME_ACTION",
                        "RAG"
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

    @Test
    void rejectsEveryMalformedCustomModeShapeAndReservedIdentity() throws Exception {
        invalidYaml("scalar-modes.yml", "modes: invalid", "list");
        invalidYaml("scalar-item.yml", "modes:\n  - invalid", "YAML object");
        invalidYaml("missing-id.yml", "modes:\n  - basedOn: CHAT_READONLY", "id");
        invalidYaml("built-in-id.yml", """
                modes:
                  - id: CHAT_READONLY
                    basedOn: CHAT_READONLY
                """, "CHAT_READONLY");
        Path reserved = tempDir.resolve("reserved-id.yml");
        Files.writeString(reserved, """
                modes:
                  - id: POST_RUN_REVIEWER
                    basedOn: CHAT_READONLY
                """);
        AgentWorkflowProperties reservedProperties = customProperties(reserved);
        assertThatThrownBy(() -> AgentRuntimeModeCustomConfigLoader.load(
                reservedProperties, new DefaultResourceLoader(), java.util.Map.of(
                        AgentRuntimeModeRegistry.CHAT_READONLY,
                        registry.required(AgentRuntimeModeRegistry.CHAT_READONLY))))
                .hasMessageContaining("reserved id");
        invalidYaml("unknown-base.yml", """
                modes:
                  - id: custom_unknown
                    basedOn: DOES_NOT_EXIST
                """, "basedOn");
        invalidYaml("duplicate-id.yml", """
                modes:
                  - id: custom_duplicate
                    basedOn: CHAT_READONLY
                  - id: custom_duplicate
                    basedOn: CHAT_READONLY
                """, "CUSTOM_DUPLICATE");
    }

    @Test
    void rejectsEveryUnapprovedCompatibilityDecisionAndCapabilityExpansion() throws Exception {
        invalidYaml("reserved-profile.yml", """
                modes:
                  - id: custom_worker
                    basedOn: CHAT_READONLY
                    compatibilityProfile: TASK_WORKER
                """, "reserved compatibilityProfile");
        invalidYaml("admin-profile.yml", """
                modes:
                  - id: custom_admin
                    basedOn: CHAT_READONLY
                    compatibilityProfile: ADMIN
                """, "ADMIN");
        invalidYaml("changed-profile.yml", """
                modes:
                  - id: custom_agent
                    basedOn: CHAT_READONLY
                    compatibilityProfile: AGENT
                """, "compatibilityProfile");
        invalidYaml("readonly-expansion.yml", """
                modes:
                  - id: custom_mutable
                    basedOn: CHAT_READONLY
                    readOnlyByDefault: false
                """, "readOnlyByDefault");
        invalidYaml("decision-expansion.yml", """
                modes:
                  - id: custom_decision
                    basedOn: CHAT_READONLY
                    allowedDecisions: [FINAL_ANSWER, CALL_AGENT]
                """, "allowed decisions");
        invalidYaml("capability-expansion.yml", """
                modes:
                  - id: custom_capability
                    basedOn: ARCHITECT_PLAN
                    capabilities:
                      allowedTypes: [RUNTIME_ACTION, UNKNOWN_TYPE]
                """, "allowedTypes");
        invalidYaml("permission-expansion.yml", """
                modes:
                  - id: custom_pipeline
                    basedOn: CHAT_READONLY
                    capabilities:
                      allowPipelines: true
                """, "allowPipelines");
        invalidYaml("bad-enum.yml", """
                modes:
                  - id: custom_enum
                    basedOn: CHAT_READONLY
                    allowedDecisions: [NOT_A_DECISION]
                """, "AgentRuntimeDecisionType");
        invalidYaml("bad-capability-map.yml", """
                modes:
                  - id: custom_bad_map
                    basedOn: CHAT_READONLY
                    capabilities: invalid
                """, "YAML object");
    }

    @Test
    void explicitExpansionFlagLoadsMapFormAliasesApprovalAndCommaSets() throws Exception {
        Path yaml = tempDir.resolve("expanded-runtime-modes.yml");
        Files.writeString(yaml, """
                modes:
                  CUSTOM_EXPANDED:
                    extends: CHAT_READONLY
                    displayName: Expanded custom
                    compatibilityProfile: ADMIN
                    readOnly: false
                    allowedDecisionTypes: FINAL_ANSWER,CALL_AGENT
                    deniedDecisionTypes: CONTROLLED_STOP
                    capabilities:
                      allowedTypes: RUNTIME_ACTION,RAG
                      allowedLevels: L2,L3
                      allowedCategories: qa,security
                      allowedTags: safe,reviewed
                      deniedTags: dangerous
                      deniedNames: destructive-agent
                      allowCustomAgents: true
                      allowPipelines: true
                      allowExternalIntegrations: true
                      allowWriteScopes: true
                      allowAdminRisk: true
                    approval:
                      requireApprovalForAnySideEffect: true
                      requireApprovalForExternalIntegration: true
                      requireApprovalForWriteScope: true
                      requireApprovalForHighRisk: true
                      allowApprovalBypassOnResume: true
                    metadata:
                      owner: qa-platform
                """);
        AgentWorkflowProperties properties = customProperties(yaml);
        properties.setRuntimeModesCustomConfigAllowScopeExpansion(true);

        AgentRuntimeModeSpec custom = new AgentRuntimeModeRegistry(
                properties, new DefaultResourceLoader()).required("custom_expanded");

        assertThat(custom.compatibilityProfile()).isEqualTo(CapabilityProfile.ADMIN);
        assertThat(custom.persona().readOnlyByDefault()).isFalse();
        assertThat(custom.decisions().allowedDecisionTypes())
                .contains(AgentRuntimeDecisionType.CALL_AGENT);
        assertThat(custom.decisions().deniedDecisionTypes())
                .contains(AgentRuntimeDecisionType.CONTROLLED_STOP);
        assertThat(custom.capabilities().allowCustomAgents()).isTrue();
        assertThat(custom.capabilities().allowPipelines()).isTrue();
        assertThat(custom.capabilities().allowExternalIntegrations()).isTrue();
        assertThat(custom.capabilities().allowWriteScopes()).isTrue();
        assertThat(custom.capabilities().allowAdminRisk()).isTrue();
        assertThat(custom.metadata()).containsEntry("owner", "qa-platform")
                .containsEntry("customMode", true);
    }

    @Test
    void disabledBlankAndMissingCustomConfigBehaveDeterministically() {
        assertThat(AgentRuntimeModeCustomConfigLoader.load(null, null, java.util.Map.of()))
                .isEmpty();
        AgentWorkflowProperties blank = new AgentWorkflowProperties();
        blank.setRuntimeModesCustomConfigEnabled(true);
        blank.setRuntimeModesConfigLocation(" ");
        assertThat(AgentRuntimeModeCustomConfigLoader.load(blank, null, java.util.Map.of()))
                .isEmpty();
        AgentWorkflowProperties missing = new AgentWorkflowProperties();
        missing.setRuntimeModesCustomConfigEnabled(true);
        missing.setRuntimeModesConfigLocation("file:/definitely/missing/runtime-modes.yml");
        assertThatThrownBy(() -> new AgentRuntimeModeRegistry(missing, new DefaultResourceLoader()))
                .hasMessageContaining("runtime-modes.yml");
    }

    private void invalidYaml(String file, String yaml, String message) throws Exception {
        Path path = tempDir.resolve(file);
        Files.writeString(path, yaml);
        AgentWorkflowProperties properties = customProperties(path);
        assertThatThrownBy(() -> new AgentRuntimeModeRegistry(properties,
                new DefaultResourceLoader())).isInstanceOf(IllegalStateException.class);
    }

    private AgentWorkflowProperties customProperties(Path yaml) {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setRuntimeModesCustomConfigEnabled(true);
        properties.setRuntimeModesConfigLocation(yaml.toUri().toString());
        return properties;
    }
}
