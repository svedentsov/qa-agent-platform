package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentSkillLifecyclePolicyTest {

    private final AgentSkillLifecyclePolicy policy = new AgentSkillLifecyclePolicy();

    @Test
    void allowsRegularSkillOnlyThroughProposalWithAuditAndRollbackMetadata() {
        AgentSkillLifecyclePolicy.SkillWriteDecision decision = policy.evaluateSkillUpdate(
                "skill:api-e2e",
                Map.of("summary", "Add retry checklist")
        );

        assertThat(decision.allowed()).isTrue();
        assertThat(decision.details())
                .containsEntry("skillLifecyclePolicy", "progressive_disclosure")
                .containsEntry("targetRef", "skill:api-e2e")
                .containsEntry("metadataOnlyBeforeView", true)
                .containsEntry("explicitSkillViewRequired", true)
                .containsEntry("proposalRequired", true)
                .containsEntry("approvalRequired", true)
                .containsEntry("directSkillWriteAllowed", false)
                .containsEntry("backupRequired", true)
                .containsEntry("rollbackMetadataRequired", true)
                .containsEntry("skillWriteBlocked", false)
                .containsEntry("reason", "proposal_required");
        assertThat(castMap(decision.details().get("auditEvent")))
                .containsEntry("eventType", "SKILL_UPDATE_POLICY")
                .containsEntry("decision", "PROPOSAL_REQUIRED")
                .containsEntry("reason", "proposal_required")
                .containsEntry("targetRef", "skill:api-e2e")
                .containsEntry("rawPayloadIncluded", false);
        assertThat(decision.details().toString()).doesNotContain("patch");
    }

    @Test
    void blocksProtectedPinnedDisabledAndPlatformManagedSkillWrites() {
        assertThat(policy.evaluateSkillUpdate("skill:protected-core", Map.of()).reason())
                .isEqualTo("protected_skill");
        assertThat(policy.evaluateSkillUpdate("skill:pinned-release", Map.of()).reason())
                .isEqualTo("pinned_skill");
        assertThat(policy.evaluateSkillUpdate("skill:api-e2e", Map.of("enabled", false)).reason())
                .isEqualTo("disabled_skill");
        assertThat(policy.evaluateSkillUpdate("platform:skill-manager", Map.of()).reason())
                .isEqualTo("platform_gate");
    }

    @Test
    void normalizesStringLifecycleFlags() {
        assertThat(policy.evaluateSkillUpdate("skill:api-e2e", Map.of("protected", " YES ")).reason())
                .isEqualTo("protected_skill");
        assertThat(policy.evaluateSkillUpdate("skill:api-e2e", Map.of("writeEnabled", " 0 ")).reason())
                .isEqualTo("disabled_skill");
    }

    @Test
    void redactsSkillLifecycleTargetBeforeExportingDetailsAndAuditEvent() {
        Map<String, Object> details = AgentSkillLifecyclePolicyDetails
                .proposalRequired("skill:api-e2e token=TOKEN_SKILL_TARGET")
                .toMap();
        Map<String, Object> auditEvent = castMap(details.get("auditEvent"));

        assertThat(details.get("targetRef").toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("TOKEN_SKILL_TARGET");
        assertThat(auditEvent.get("targetRef").toString())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("TOKEN_SKILL_TARGET");
    }

    @Test
    void exportsImmutableLifecycleDetailsAndAuditEvent() {
        Map<String, Object> details = AgentSkillLifecyclePolicyDetails
                .proposalRequired("skill:api-e2e")
                .toMap();
        Map<String, Object> auditEvent = castMap(details.get("auditEvent"));

        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> auditEvent.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void skillWriteDecisionSnapshotsNestedDetails() {
        Map<String, Object> auditEvent = new LinkedHashMap<>();
        auditEvent.put("decision", "before");
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("auditEvent", auditEvent);

        AgentSkillLifecyclePolicy.SkillWriteDecision decision =
                new AgentSkillLifecyclePolicy.SkillWriteDecision(true, "proposal_required", details);
        auditEvent.put("decision", "after");

        Map<String, Object> exportedAuditEvent = (Map<String, Object>) decision.details().get("auditEvent");

        assertThat(exportedAuditEvent).containsEntry("decision", "before");
        assertThatThrownBy(() -> decision.details().put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> exportedAuditEvent.put("decision", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
