package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Stable facade for ordered pre-planner rules and post-planner safety enforcement.
 */
@Component
class OrderedAgentRuntimeDecisionPolicy {

    private final PostPlannerDecisionEnforcer enforcer;
    private final AgentRuntimeDecisionRuleChain prePlannerRules;

    OrderedAgentRuntimeDecisionPolicy() {
        this(new MultilingualDeterministicCommandParser());
    }

    @Autowired
    OrderedAgentRuntimeDecisionPolicy(MultilingualDeterministicCommandParser deterministicCommandParser) {
        MultilingualDeterministicCommandParser parser = deterministicCommandParser == null
                ? new MultilingualDeterministicCommandParser()
                : deterministicCommandParser;
        this.enforcer = new PostPlannerDecisionEnforcer();
        this.prePlannerRules = new AgentRuntimeDecisionRuleChain(parser);
    }

    Optional<AgentRuntimeDecision> prePlannerDecision(AgentRuntimeState state) {
        return prePlannerRules.evaluate(state);
    }

    AgentRuntimeDecision enforce(AgentRuntimeDecision decision, AgentRuntimeState state) {
        return enforcer.enforce(decision, state);
    }

    List<String> orderedPrePlannerRuleIds() {
        return prePlannerRules.orderedRuleIds();
    }

    String fallbackRuleId() {
        return prePlannerRules.fallbackId();
    }
}
