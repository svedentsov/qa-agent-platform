package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.orchestration.runtime.capability.AgentCapabilityCatalog;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentDelegationPolicyTest {

    private final AgentDelegationPolicy policy = new AgentDelegationPolicy();

    @Test
    void blocksLeafChildDelegationWithTraceSafeDetails() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Try nested delegation"),
                "leaf should not delegate"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-leaf", Map.of(
                        AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        Optional<AgentRuntimeObservation> block = policy.denyIfBlocked(
                decision,
                state,
                UUID.randomUUID(),
                false,
                false
        );

        assertThat(block).isPresent();
        assertThat(block.get().status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(block.get().details())
                .containsEntry("delegationPolicyBlocked", true)
                .containsEntry("currentRole", AgentDelegationPolicy.ROLE_LEAF)
                .containsEntry("rawPromptIncluded", false);
        @SuppressWarnings("unchecked")
        List<String> restrictedActions = (List<String>) block.get().details().get("leafRestrictedActions");
        assertThat(restrictedActions)
                .contains("delegate", "memory_write", "skill_write", "parent_control");
    }

    @Test
    void normalizesNonStringDelegationRoleBeforePolicyCheck() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist",
                Map.of("subtask", "Try nested delegation"),
                "leaf should not delegate"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-leaf", Map.of(
                        AgentDelegationPolicy.ROLE_KEY, new KeyAlias(" leaf ")
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        Optional<AgentRuntimeObservation> block = policy.denyIfBlocked(
                decision,
                state,
                UUID.randomUUID(),
                false,
                false
        );

        assertThat(block).isPresent();
        assertThat(block.get().details()).containsEntry("currentRole", AgentDelegationPolicy.ROLE_LEAF);
    }

    @Test
    void redactsBlockedDelegationTargetBeforeTraceDetailsCanReachUi() {
        String secret = "TOKEN_SECRET_DELEGATION_POLICY_20260630";
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "read-only-checklist token=" + secret,
                Map.of("subtask", "Try nested delegation"),
                "leaf should not delegate"
        );
        AgentRuntimeState state = new AgentRuntimeState(
                null,
                new AgentContext(UUID.randomUUID(), "trace-leaf", Map.of(
                        AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF
                )),
                new AgentCapabilityCatalog(0, CapabilityProfile.AGENT, Instant.now(), List.of(), List.of()),
                List.of(),
                0
        );

        Optional<AgentRuntimeObservation> block = policy.denyIfBlocked(
                decision,
                state,
                UUID.randomUUID(),
                false,
                false
        );

        assertThat(block).isPresent();
        assertThat((String) block.get().details().get(AgentRuntimeContextKeys.TARGET))
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThat(block.get().details().toString()).doesNotContain(secret);
    }

    @Test
    void emitsLeafChildContextMetadata() {
        Map<String, Object> metadata = policy.childContextMetadata();

        assertThat(metadata)
                .containsEntry(AgentDelegationPolicy.ROLE_KEY, AgentDelegationPolicy.ROLE_LEAF)
                .containsEntry(AgentDelegationPolicy.CHILD_CAN_DELEGATE_KEY, false)
                .containsEntry(AgentDelegationPolicy.CHILD_CAN_WRITE_MEMORY_KEY, false)
                .containsEntry(AgentDelegationPolicy.CHILD_CAN_WRITE_SKILLS_KEY, false)
                .containsEntry(AgentDelegationPolicy.PARENT_CONTROL_TOOLS_VISIBLE_KEY, false)
                .containsEntry("rawPromptIncluded", false);
        assertThatThrownBy(() -> metadata.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> allowedToolsets(metadata).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void emitsParentTraceMetadataFromTypedDetails() {
        assertThat(policy.parentTraceMetadata(true, false))
                .containsEntry("parentRole", AgentDelegationPolicy.ROLE_ORCHESTRATOR)
                .containsEntry("childRole", AgentDelegationPolicy.ROLE_LEAF)
                .containsEntry("childToolsetProfile", "read_only_child")
                .containsEntry("background", true)
                .containsEntry("parallel", false)
                .containsEntry("rawPromptIncluded", false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void blockedTraceDetailsKeepEmptyStringsForNullableIdentifiers() {
        AgentRuntimeDecision decision = new AgentRuntimeDecision(
                AgentRuntimeDecisionType.DELEGATE_TASK,
                " ",
                Map.of(),
                "blank target"
        );

        Map<String, Object> details = AgentDelegationPolicyBlockedTraceDetails.from(
                decision,
                null,
                true,
                true,
                List.of("delegate")
        ).toMap();

        assertThat(details)
                .containsEntry(AgentRuntimeContextKeys.TARGET, "")
                .containsEntry(AgentRuntimeContextKeys.PARENT_EXECUTION_ID, "")
                .containsEntry("background", true)
                .containsEntry("parallel", true);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> ((List<String>) details.get("leafRestrictedActions")).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    private record KeyAlias(String key) {

        @Override
        public String toString() {
            return key;
        }
    }

    @SuppressWarnings("unchecked")
    private List<Object> allowedToolsets(Map<String, Object> metadata) {
        return (List<Object>) metadata.get(AgentDelegationPolicy.ALLOWED_TOOLSETS_KEY);
    }
}
