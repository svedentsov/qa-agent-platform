package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandIntent;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Objects;
import java.util.Optional;

import static com.svedentsov.qa.orchestration.runtime.loop.TmsOperationClarifications.*;

/** Ordered decision rule: ambiguous-tms-operation. */
final class AmbiguousTmsDecisionRule implements AgentRuntimeDecisionRule {

    private final MultilingualDeterministicCommandParser commandParser;

    AmbiguousTmsDecisionRule(MultilingualDeterministicCommandParser commandParser) {
        this.commandParser = Objects.requireNonNull(commandParser, "commandParser");
    }

    @Override
    public String id() {
        return "ambiguous-tms-operation";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        if (commandParser.parse(state.request().query())
                .filter(command -> command.intent() != DeterministicCommandIntent.LIST)
                .isPresent()) {
            return Optional.empty();
        }
        return tmsAmbiguousOperationClarification(state.request().query());
    }
}
