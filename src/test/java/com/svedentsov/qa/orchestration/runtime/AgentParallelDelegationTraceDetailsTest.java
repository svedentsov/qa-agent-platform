package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentParallelDelegationTraceDetailsTest {

    @Test
    void redactsTargetsApprovalAndChildDetailsBeforeExportingAggregateTrace() {
        UUID parentExecutionId = UUID.randomUUID();
        UUID trajectoryExecutionId = UUID.randomUUID();
        String secret = "TOKEN_SECRET_PARALLEL_TRACE_DETAILS_20260630";
        AgentRuntimeObservation observation = new AgentRuntimeObservation(
                "subagent token=" + secret,
                AgentRuntimeObservation.Status.SUCCESS,
                "summary token=" + secret,
                Map.of(
                        "target", "alpha token=" + secret,
                        "childExecutionId", UUID.randomUUID().toString(),
                        "trajectoryExecutionId", trajectoryExecutionId.toString(),
                        "verifiableHandleKeys", List.of("handle token=" + secret)
                )
        );

        Map<String, Object> details = new AgentParallelDelegationAggregateTraceDetails(
                parentExecutionId,
                List.of("alpha token=" + secret, "beta"),
                List.of(observation),
                true,
                "approval token=" + secret,
                42
        ).toMap();

        assertThat(details.toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("parentExecutionId", parentExecutionId.toString())
                .containsEntry("approvalSatisfied", true)
                .containsEntry("targetCount", 2)
                .containsEntry("successCount", 1L)
                .containsEntry("subtaskLength", 42);

        @SuppressWarnings("unchecked")
        List<String> targets = (List<String>) details.get("targets");
        assertThat(targets).contains("alpha token=" + AgentRuntimeRedactor.REDACTED, "beta");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> targets.add("later"))
                .isInstanceOf(UnsupportedOperationException.class);

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> childResults = (List<Map<String, Object>>) details.get("childResults");
        assertThat(childResults).singleElement()
                .satisfies(child -> assertThat(child.toString())
                        .doesNotContain(secret)
                        .contains(AgentRuntimeRedactor.REDACTED));
        Map<String, Object> child = childResults.get(0);
        assertThat(child).containsEntry("trajectoryExecutionId", trajectoryExecutionId.toString());
        assertThatThrownBy(() -> childResults.add(Map.of()))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> child.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        @SuppressWarnings("unchecked")
        List<String> handleKeys = (List<String>) child.get("verifiableHandleKeys");
        assertThatThrownBy(() -> handleKeys.add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void childTraceHandlesMissingObservation() {
        Map<String, Object> details = new AgentParallelDelegationChildTraceDetails(null).toMap();

        assertThat(details)
                .containsEntry("capabilityName", "")
                .containsEntry("status", "")
                .containsEntry("summary", "")
                .containsEntry("summaryLength", 0);
    }
}
