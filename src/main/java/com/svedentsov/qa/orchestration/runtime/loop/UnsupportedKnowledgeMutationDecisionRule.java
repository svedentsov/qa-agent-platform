package com.svedentsov.qa.orchestration.runtime.loop;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandDomain;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.command.UnsupportedKnowledgeMutationPolicy;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import java.util.Objects;
import java.util.Optional;

/**
 * Returns an explicit no-side-effect result for Knowledge mutations that have no executor.
 */
final class UnsupportedKnowledgeMutationDecisionRule implements AgentRuntimeDecisionRule {

    private final MultilingualDeterministicCommandParser commandParser;

    UnsupportedKnowledgeMutationDecisionRule(MultilingualDeterministicCommandParser commandParser) {
        this.commandParser = Objects.requireNonNull(commandParser, "commandParser");
    }

    @Override
    public String id() {
        return "unsupported-knowledge-mutation";
    }

    @Override
    public Optional<AgentRuntimeDecision> evaluate(AgentRuntimeState state) {
        String query = state == null || state.request() == null ? null : state.request().query();
        if (hasSupportedNonKnowledgeCommand(query)) {
            return Optional.empty();
        }
        if (UnsupportedKnowledgeMutationPolicy.isUnsupportedCreate(query)) {
            return Optional.of(AgentRuntimeDecision.controlledStopWithAnswer(
                "Создание Knowledge-страниц через агентский чат сейчас не поддерживается. "
                    + "Я не создавал сущность. Создайте страницу через интерфейс Knowledge, "
                    + "после чего можно передать её точный URL для чтения или поддержанной операции.",
                "Knowledge page creation has no deterministic executor and must not claim success."
            ));
        }
        if (UnsupportedKnowledgeMutationPolicy.isUnsupportedAnaphoricMove(query)) {
            return Optional.of(AgentRuntimeDecision.controlledStopWithAnswer(
                "Я не могу переместить «созданную страницу»: в запросе нет UUID или точного URL "
                    + "реально существующей Knowledge-страницы. Перенос не выполнялся. "
                    + "Создайте страницу через UI и укажите её точный URL.",
                "An anaphoric Knowledge move has no verified persisted target."
            ));
        }
        return Optional.empty();
    }

    private boolean hasSupportedNonKnowledgeCommand(String query) {
        return commandParser.parse(query)
                .filter(command -> command.domain() != DeterministicCommandDomain.KNOWLEDGE_BASE)
                .isPresent();
    }
}
