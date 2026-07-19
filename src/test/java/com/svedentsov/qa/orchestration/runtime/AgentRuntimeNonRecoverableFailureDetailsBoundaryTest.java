package com.svedentsov.qa.orchestration.runtime;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentRuntimeNonRecoverableFailureDetailsBoundaryTest {

    @Test
    void decisionUsesSafeDefaultAndRedactsSuppliedMarker() {
        assertThat(AgentRuntimeNonRecoverableFailureDetails.decision(null).toMap())
            .containsEntry("marker", "NON_RECOVERABLE_FAILURE")
            .doesNotContainKeys("taskId", "sessionId", "errorType");
        assertThat(AgentRuntimeNonRecoverableFailureDetails.decision(" ").toMap())
            .containsEntry("marker", "NON_RECOVERABLE_FAILURE");
        assertThat(AgentRuntimeNonRecoverableFailureDetails.decision(" marker ").toMap())
            .containsEntry("marker", "marker");
    }

    @Test
    void failedIncludesPresentIdsAndOmitsMissingOnes() {
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        Map<String, Object> present = AgentRuntimeNonRecoverableFailureDetails
            .failed(taskId, sessionId, "failure").toMap();
        assertThat(present)
            .containsEntry("taskId", taskId.toString())
            .containsEntry("sessionId", sessionId.toString())
            .containsEntry("errorType", AgentRuntimeFailedException.class.getSimpleName());

        Map<String, Object> missing = AgentRuntimeNonRecoverableFailureDetails
            .failed(null, null, "failure").toMap();
        assertThat(missing).doesNotContainKeys("taskId", "sessionId");
    }

    @Test
    void mapHandlesNullAndBlankOptionalFieldsIndependently() {
        AgentRuntimeNonRecoverableFailureDetails details = new AgentRuntimeNonRecoverableFailureDetails(
            "marker", null, " ", "fixture", null, false, true, true, false);
        assertThat(details.toMap()).doesNotContainKeys("taskId", "sessionId", "errorType");
    }
}
