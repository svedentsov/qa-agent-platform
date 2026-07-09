package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeDelegatedTaskFailureDetailsTest {

    @Test
    void exportsMissingTargetDetails() {
        Map<String, Object> details = AgentRuntimeDelegatedTaskFailureDetails.missingTarget().toMap();

        assertThat(details)
                .containsEntry("decisionType", "DELEGATE_TASK")
                .doesNotContainKey("target");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsUnavailableTargetDetails() {
        Map<String, Object> details = AgentRuntimeDelegatedTaskFailureDetails
                .targetUnavailable("root-cause-analyzer")
                .toMap();

        assertThat(details)
                .containsEntry("target", "root-cause-analyzer")
                .doesNotContainKey("parallel");
    }

    @Test
    void exportsParallelUnavailableTargetDetails() {
        List<String> targets = List.of("root-cause-analyzer", "read-only-checklist");

        Map<String, Object> details = AgentRuntimeDelegatedTaskFailureDetails
                .parallelTargetUnavailable("root-cause-analyzer", targets)
                .toMap();

        assertThat(details)
                .containsEntry("target", "root-cause-analyzer")
                .containsEntry("targets", targets)
                .containsEntry("parallel", true)
                .doesNotContainKey("requiresApproval");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> targets(details).add("later"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsParallelApprovalBlockedDetails() {
        List<String> targets = List.of("data-subset-masker", "read-only-checklist");

        Map<String, Object> details = AgentRuntimeDelegatedTaskFailureDetails
                .parallelTargetRequiresApproval("data-subset-masker", targets)
                .toMap();

        assertThat(details)
                .containsEntry("target", "data-subset-masker")
                .containsEntry("targets", targets)
                .containsEntry("parallel", true)
                .containsEntry("requiresApproval", true);
    }

    @Test
    void redactsTargetAndTargetsBeforeExportingFailureDetails() {
        Map<String, Object> details = AgentRuntimeDelegatedTaskFailureDetails
                .parallelTargetUnavailable(
                        "agent TOKEN_SECRET_DELEGATED_TASK_FAILURE_20260630",
                        List.of(
                                "root-cause-analyzer",
                                "agent TOKEN_SECRET_DELEGATED_TASK_FAILURE_20260630"
                        )
                )
                .toMap();

        assertThat(details.toString())
                .doesNotContain("TOKEN_SECRET_DELEGATED_TASK_FAILURE_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("parallel", true)
                .doesNotContainKey("requiresApproval");
    }

    @SuppressWarnings("unchecked")
    private List<String> targets(Map<String, Object> details) {
        return (List<String>) details.get("targets");
    }
}
