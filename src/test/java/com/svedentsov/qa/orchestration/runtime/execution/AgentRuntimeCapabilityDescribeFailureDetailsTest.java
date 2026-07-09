package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.CapabilityProfile;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AgentRuntimeCapabilityDescribeFailureDetailsTest {

    @Test
    void exportsMissingTargetDetails() {
        Map<String, Object> details = AgentRuntimeCapabilityDescribeFailureDetails.missingTarget().toMap();

        assertThat(details)
                .containsEntry("decisionType", "CAPABILITY_DESCRIBE")
                .doesNotContainKey("requestedCapability");
        assertThatThrownBy(() -> details.put("later", "mutation"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void exportsWorkerOnlyScopeDenialDetails() {
        Map<String, Object> details = AgentRuntimeCapabilityDescribeFailureDetails
                .workerOnly("TASK_BOARD_COMPLETE", CapabilityProfile.AGENT)
                .toMap();

        assertThat(details)
                .containsEntry("requestedCapability", "TASK_BOARD_COMPLETE")
                .containsEntry("scopeDenied", true)
                .containsEntry("workerOnly", true)
                .containsEntry("hiddenFromNormalChat", true)
                .containsEntry("requiredCapabilityProfile", CapabilityProfile.TASK_WORKER.name())
                .containsEntry("currentCapabilityProfile", CapabilityProfile.AGENT.name())
                .doesNotContainKey("decisionType");
    }

    @Test
    void redactsRequestedCapabilityBeforeExportingFailureDetails() {
        Map<String, Object> details = AgentRuntimeCapabilityDescribeFailureDetails
                .workerOnly("TASK_BOARD_COMPLETE TOKEN_SECRET_CAPABILITY_DESCRIBE_20260630", CapabilityProfile.AGENT)
                .toMap();

        assertThat(details.toString())
                .doesNotContain("TOKEN_SECRET_CAPABILITY_DESCRIBE_20260630")
                .contains(AgentRuntimeRedactor.REDACTED);
        assertThat(details)
                .containsEntry("scopeDenied", true)
                .containsEntry("workerOnly", true);
    }
}
