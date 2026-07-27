package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.orchestration.runtime.loop.TmsEvidencePolicy.*;

/** Ordered decision rule: exact-tms-test-case-evidence. */
final class ExactTmsTestCaseEvidenceDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "exact-tms-test-case-evidence";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        Optional<UUID> testCaseId = exactTmsTestCaseReadId(state);
        return testCaseId.map(id -> exactTmsTestCaseEvidenceDecision(state, id));
    }
}
