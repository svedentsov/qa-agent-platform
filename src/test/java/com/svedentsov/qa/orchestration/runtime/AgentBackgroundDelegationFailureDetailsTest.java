package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentBackgroundDelegationFailureDetailsTest {

    @Test
    void exportsMissingTargetDetails() {
        Map<String, Object> details = AgentBackgroundDelegationFailureDetails.missingTarget().toMap();

        assertThat(details)
                .containsEntry("decisionType", "DELEGATE_TASK")
                .doesNotContainKey("target");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsMaxDepthDetails() {
        UUID parentExecutionId = UUID.randomUUID();

        Map<String, Object> details = AgentBackgroundDelegationFailureDetails
                .maxDepth("read-only-checklist", parentExecutionId, 3, 3)
                .toMap();

        assertThat(details)
                .containsEntry("target", "read-only-checklist")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("delegationDepth", 3)
                .containsEntry("maxDelegationDepth", 3)
                .doesNotContainKey("decisionType");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetBeforeExportingMaxDepthDetails() {
        String secret = "TOKEN_SECRET_BACKGROUND_DELEGATION_20260630";

        Map<String, Object> details = AgentBackgroundDelegationFailureDetails
                .maxDepth("read-only-checklist token=" + secret, UUID.randomUUID(), 3, 3)
                .toMap();

        assertThat((String) details.get("target"))
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThat(details.toString()).doesNotContain(secret);
    }
}
