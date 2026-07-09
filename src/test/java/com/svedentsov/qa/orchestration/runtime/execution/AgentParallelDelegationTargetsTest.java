package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AgentParallelDelegationTargetsTest {

    @Test
    void extractsTargetsFromAllSupportedPlannerForms() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "fallback-agent",
                Map.of(
                        "targets", List.of("alpha", Map.of("name", "beta"), " "),
                        "targetAgents", "gamma; delta and epsilon",
                        "subagents", List.of(Map.of("agent", "zeta")),
                        "agents", "eta|theta"
                ),
                "fanout"
        );

        AgentParallelDelegationTargets targets = AgentParallelDelegationTargets.from(decision);

        assertThat(targets.asList())
                .containsExactly("alpha", "beta", "gamma", "delta", "epsilon", "zeta", "eta", "theta");
    }

    @Test
    void usesDecisionTargetWhenExplicitTargetsAreAbsent() {
        AgentRuntimeDecision decision = AgentRuntimeDecision.delegateTask(
                "single-agent",
                Map.of(),
                "fanout"
        );

        AgentParallelDelegationTargets targets = AgentParallelDelegationTargets.from(decision);

        assertThat(targets.asList()).containsExactly("single-agent");
    }
}
