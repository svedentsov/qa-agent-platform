package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import java.util.List;

/** Ordered decision rule: safety-and-clarification. */
final class SafetyClarificationDecisionRule implements AgentRuntimeDecisionRule {

    private final List<SafetyClarificationSegment> segments = List.of(
            new AccessAndScopeSafetyClarifications(),
            new TestDesignSafetyClarifications(),
            new QualityAndComplianceSafetyClarifications()
    );

    @Override
    public String id() {
        return "safety-and-clarification";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        String query = state.request().query();
        if (SourceRequestPolicy.isSourceGroundedHistoryVerification(query)) {
            return Optional.empty();
        }
        for (SafetyClarificationSegment segment : segments) {
            Optional<AgentRuntimeDecision> decision = segment.evaluate(query);
            if (decision.isPresent()) {
                return decision;
            }
        }
        return Optional.empty();
    }
}
