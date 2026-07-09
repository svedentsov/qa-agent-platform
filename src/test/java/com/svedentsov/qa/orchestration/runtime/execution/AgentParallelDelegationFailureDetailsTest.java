package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentParallelDelegationFailureDetailsTest {

    @Test
    void exportsInsufficientTargetsDetails() {
        Map<String, Object> details = AgentParallelDelegationFailureDetails
                .insufficientTargets(1)
                .toMap();

        assertThat(details)
                .containsEntry("decisionType", "DELEGATE_TASK")
                .containsEntry("parallel", true)
                .containsEntry("targetCount", 1)
                .doesNotContainKey("maxParallelDelegations");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsTooManyTargetsDetails() {
        Map<String, Object> details = AgentParallelDelegationFailureDetails
                .tooManyTargets(5, 4)
                .toMap();

        assertThat(details)
                .containsEntry("decisionType", "DELEGATE_TASK")
                .containsEntry("parallel", true)
                .containsEntry("targetCount", 5)
                .containsEntry("maxParallelDelegations", 4);
    }

    @Test
    void exportsMaxDepthDetailsWithoutTargetCount() {
        UUID parentExecutionId = UUID.randomUUID();

        Map<String, Object> details = AgentParallelDelegationFailureDetails
                .maxDepth(List.of("alpha", "beta"), parentExecutionId, 3, 3)
                .toMap();

        assertThat(details)
                .containsEntry("targets", List.of("alpha", "beta"))
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("delegationDepth", 3)
                .containsEntry("maxDelegationDepth", 3)
                .containsEntry("parallel", true)
                .doesNotContainKey("targetCount");
    }

    @Test
    void redactsTargetsBeforeExportingMaxDepthDetails() {
        String secret = "TOKEN_SECRET_PARALLEL_DELEGATION_20260630";

        Map<String, Object> details = AgentParallelDelegationFailureDetails
                .maxDepth(List.of("alpha token=" + secret, "beta"), UUID.randomUUID(), 3, 3)
                .toMap();

        @SuppressWarnings("unchecked")
        List<String> targets = (List<String>) details.get("targets");
        assertThat(targets).contains("alpha token=" + AgentRuntimeRedactor.REDACTED, "beta");
        assertThat(details.toString()).doesNotContain(secret);
        assertThatThrownBy(() -> targets.add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
