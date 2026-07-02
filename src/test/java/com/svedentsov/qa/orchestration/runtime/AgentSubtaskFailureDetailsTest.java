package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentSubtaskFailureDetailsTest {

    @Test
    void exportsMissingTargetDetails() {
        Map<String, Object> details = AgentSubtaskFailureDetails.missingTarget().toMap();

        assertThat(details)
                .containsEntry("decisionType", "DELEGATE_TASK")
                .doesNotContainKey("target");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsMaxDepthDetails() {
        UUID parentExecutionId = UUID.randomUUID();

        Map<String, Object> details = AgentSubtaskFailureDetails
                .maxDepth("root-cause-analyzer", parentExecutionId, 1, 1)
                .toMap();

        assertThat(details)
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("delegationDepth", 1)
                .containsEntry("maxDelegationDepth", 1)
                .doesNotContainKey("decisionType");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsChildExecutionErrorDetails() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID childExecutionId = UUID.randomUUID();

        Map<String, Object> details = AgentSubtaskFailureDetails
                .childExecutionError(
                        "root-cause-analyzer",
                        parentExecutionId,
                        childExecutionId,
                        new IllegalStateException("boom")
                )
                .toMap();

        assertThat(details)
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("childExecutionId", childExecutionId.toString())
                .containsEntry("errorType", "IllegalStateException")
                .doesNotContainKey("decisionType");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void redactsTargetBeforeExportingChildExecutionErrorDetails() {
        String secret = "TOKEN_SECRET_SUBTASK_FAILURE_20260630";

        Map<String, Object> details = AgentSubtaskFailureDetails
                .childExecutionError(
                        "root-cause-analyzer token=" + secret,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        new IllegalStateException("boom")
                )
                .toMap();

        assertThat((String) details.get("target"))
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain(secret);
        assertThat(details.toString()).doesNotContain(secret);
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
