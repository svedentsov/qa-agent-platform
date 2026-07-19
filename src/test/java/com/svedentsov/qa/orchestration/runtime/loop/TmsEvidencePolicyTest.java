package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedFinalGate;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class TmsEvidencePolicyTest {

    @Test
    void rawTmsSuccessDoesNotSatisfyEvidencePolicy() {
        AgentRuntimeObservation observation = tmsObservation(
                AgentRuntimeObservation.Status.SUCCESS,
                false
        );

        assertThat(TmsEvidencePolicy.hasTmsEvidenceObservation(state(observation))).isFalse();
    }

    @Test
    void failedTmsObservationCannotSatisfyPolicyEvenWithSpoofedMarker() {
        AgentRuntimeObservation observation = tmsObservation(
                AgentRuntimeObservation.Status.FAILURE,
                true
        );

        assertThat(TmsEvidencePolicy.hasTmsEvidenceObservation(state(observation))).isFalse();
    }

    @Test
    void successfulRegistryValidatedTmsObservationSatisfiesEvidencePolicy() {
        AgentRuntimeObservation observation = tmsObservation(
                AgentRuntimeObservation.Status.SUCCESS,
                true
        );

        assertThat(TmsEvidencePolicy.hasTmsEvidenceObservation(state(observation))).isTrue();
    }

    private AgentRuntimeState state(AgentRuntimeObservation observation) {
        return new AgentRuntimeState(null, null, null, List.of(observation), 1);
    }

    private AgentRuntimeObservation tmsObservation(
            AgentRuntimeObservation.Status status,
            boolean registryValidated
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("evidenceType", "TMS_TEST_CASE_TITLE_LOOKUP");
        if (registryValidated) {
            details.put(AgentRuntimeGroundedFinalGate.OBSERVATION_REGISTRY_EVIDENCE_VALIDATED, true);
        }
        return new AgentRuntimeObservation(
                "CALL_RAG",
                status,
                "TMS lookup",
                details
        );
    }
}
