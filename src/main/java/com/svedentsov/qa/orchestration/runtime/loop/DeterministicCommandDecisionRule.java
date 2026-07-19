package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Objects;
import java.util.Optional;

/** Typed deterministic command extraction before model planning. */
final class DeterministicCommandDecisionRule implements AgentRuntimeDecisionRule {

    private final MultilingualDeterministicCommandParser parser;

    DeterministicCommandDecisionRule(MultilingualDeterministicCommandParser parser) {
        this.parser = Objects.requireNonNull(parser, "parser");
    }

    @Override
    public String id() {
        return "deterministic-command";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        return parser.parse(state.request().query())
                .map(command -> AgentRuntimeDecision.deterministicCommand(
                        command.toMap(),
                        "Explicit state-changing command parsed before model planning."
                ));
    }
}
