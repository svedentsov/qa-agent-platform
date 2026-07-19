package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.ConversationHistoryAnswers.*;
import static com.svedentsov.qa.orchestration.runtime.loop.SourceRequestPolicy.isSourceGroundedHistoryVerification;

/** Ordered decision rule: conversation-history. */
final class ConversationHistoryDecisionRule implements AgentRuntimeDecisionRule {

    @Override
    public String id() {
        return "conversation-history";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        if (isSourceGroundedHistoryVerification(state.request().query())) {
            return Optional.empty();
        }
        return explicitHistoryAnswer(state, state.request().query());
    }
}
