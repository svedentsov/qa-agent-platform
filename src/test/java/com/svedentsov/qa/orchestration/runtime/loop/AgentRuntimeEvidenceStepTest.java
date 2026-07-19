package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedFinalGate;
import org.junit.jupiter.api.Test;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AgentRuntimeEvidenceStepTest {

    @Test
    void unavailableEvidenceCoordinatorFailsClosedWhenManifestIsPresent() {
        AgentWorkflowProperties properties = new AgentWorkflowProperties();
        properties.setGroundedFinalGateEnabled(true);
        AgentRuntimeEvidenceStep step = new AgentRuntimeEvidenceStep(null, properties);

        StepVerifier.create(step.finalVerdict(
                        mock(AgentRuntimeState.class),
                        List.of(UUID.fromString("75000000-0000-0000-0000-000000000001"))))
                .assertNext(verdict -> {
                    assertThat(verdict.allowsCompletion()).isFalse();
                    assertThat(verdict.reasonCode()).isEqualTo("EVIDENCE_GATE_UNAVAILABLE");
                })
                .verifyComplete();
    }

    @Test
    void blockedVerdictProducesTypedRetryableObservation() {
        AgentRuntimeEvidenceStep step = new AgentRuntimeEvidenceStep(
                null, new AgentWorkflowProperties());
        AgentRuntimeObservation observation = step.blockedObservation(
                AgentRuntimeGroundedFinalGate.Verdict.blocked("NO_USED_EVIDENCE_IDS"));

        assertThat(observation.status()).isEqualTo(AgentRuntimeObservation.Status.FAILURE);
        assertThat(observation.details())
                .containsEntry("groundedFinalBlocked", true)
                .containsEntry("failureCode", "NO_USED_EVIDENCE_IDS")
                .containsEntry("retryable", true);
    }
}
