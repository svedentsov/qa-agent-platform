package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeCorrelationIds;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedEvidenceCoordinator;
import com.svedentsov.qa.orchestration.runtime.evidence.AgentRuntimeGroundedFinalGate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Grounded evidence preparation, persistence and final-verdict protocol step. */
@Component
class AgentRuntimeEvidenceStep {
    private final AgentRuntimeGroundedEvidenceCoordinator coordinator;
    private final AgentWorkflowProperties properties;
    private final ValidatedSourceCompletionDecisionRule sourceCompletionRule =
            new ValidatedSourceCompletionDecisionRule();

    AgentRuntimeEvidenceStep(AgentRuntimeGroundedEvidenceCoordinator coordinator,
                             AgentWorkflowProperties properties) {
        this.coordinator = coordinator;
        this.properties = properties;
    }

    Mono<AgentRuntimeGroundedFinalGate.Verdict> finalVerdict(AgentRuntimeState state,
                                                             List<UUID> usedEvidenceIds) {
        if (!properties.isGroundedFinalGateEnabled() && (usedEvidenceIds == null || usedEvidenceIds.isEmpty())) {
            return Mono.just(AgentRuntimeGroundedFinalGate.Verdict.notRequired());
        }
        if (coordinator != null) return coordinator.evaluateFinal(state, usedEvidenceIds);
        return Mono.just(AgentRuntimeGroundedFinalGate.isGroundingRequired(state)
                || usedEvidenceIds != null && !usedEvidenceIds.isEmpty()
                ? AgentRuntimeGroundedFinalGate.Verdict.blocked("EVIDENCE_GATE_UNAVAILABLE")
                : AgentRuntimeGroundedFinalGate.Verdict.notRequired());
    }

    Mono<Optional<AgentRuntimeDecision>> sourceCompletionDecision(AgentRuntimeState state) {
        if (coordinator == null || !properties.isGroundedFinalGateEnabled()) {
            return Mono.just(Optional.empty());
        }
        return coordinator.validatedSourceCompletionEvidence(state)
                .map(evidence -> sourceCompletionRule.evaluate(state, evidence));
    }

    AgentRuntimeState prepare(AgentRuntimeDecision decision, AgentRuntimeState state,
                              AgentRuntimeCorrelationIds correlation) {
        return coordinator == null ? state : coordinator.prepareExecution(decision, state, correlation);
    }

    Mono<AgentRuntimeObservation> persist(AgentRuntimeDecision decision, AgentRuntimeState state,
                                          AgentRuntimeObservation observation,
                                          AgentRuntimeCorrelationIds correlation, int iteration) {
        return coordinator == null ? Mono.just(observation) : coordinator.persistObservation(
                decision, state, observation, correlation, iteration);
    }

    AgentRuntimeObservation blockedObservation(AgentRuntimeGroundedFinalGate.Verdict verdict) {
        String reasonCode = reasonCode(verdict);
        return new AgentRuntimeObservation(
                "GROUNDED_FINAL_GATE",
                AgentRuntimeObservation.Status.FAILURE,
                "Source-grounded completion was blocked (" + reasonCode + ").",
                java.util.Map.of(
                        "groundedFinalBlocked", true,
                        "failureCode", reasonCode,
                        "retryable", true
                ),
                "tool",
                "grounded_final_gate",
                "Source-grounded completion was blocked (" + reasonCode + ").",
                "FINAL_ANSWER was rejected with " + reasonCode
                        + ". Retrieve authorized source evidence before answering."
        );
    }

    String reasonCode(AgentRuntimeGroundedFinalGate.Verdict verdict) {
        return verdict == null || verdict.reasonCode() == null
                ? "GROUNDING_REQUIRED"
                : verdict.reasonCode();
    }
}
