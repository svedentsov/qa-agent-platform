package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;
import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;
import com.svedentsov.qa.orchestration.runtime.command.AgentRuntimeDeterministicCommandExecutor;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;
import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Явный реестр встроенных исполнителей. Добавляемые через SPI возможности сюда не попадают:
 * ими владеет {@code AgentRuntimeCapabilityRegistry}. Этот класс содержит только стабильные
 * системные типы решений и не создаёт исполнителей на лету.
 */
final class AgentRuntimeBuiltInCapabilityRegistry {

    private final Map<AgentRuntimeDecisionType, RuntimeCapabilityExecutor> executors;

    AgentRuntimeBuiltInCapabilityRegistry(
            AgentRuntimeCapabilityCatalogExecutor catalogExecutor,
            AgentRuntimeRagCapabilityExecutor ragExecutor,
            AgentRuntimeSessionSearchExecutor sessionSearchExecutor,
            AgentRuntimeSkillViewExecutor skillViewExecutor,
            AgentRuntimeUpdateProposalExecutor updateProposalExecutor,
            AgentRuntimeAgentCallExecutor agentCallExecutor,
            AgentRuntimeDelegatedTaskExecutor delegatedTaskExecutor,
            AgentRuntimePipelineExecutor pipelineExecutor,
            AgentRuntimeDeterministicCommandExecutor deterministicCommandExecutor,
            RuntimeCapabilityExecutor sourceCapabilityExecutor
    ) {
        EnumMap<AgentRuntimeDecisionType, RuntimeCapabilityExecutor> configured =
                new EnumMap<>(AgentRuntimeDecisionType.class);
        configured.put(AgentRuntimeDecisionType.CAPABILITY_SEARCH,
                (decision, state, taskId) -> Mono.just(catalogExecutor.search(decision, state)));
        configured.put(AgentRuntimeDecisionType.CAPABILITY_DESCRIBE,
                (decision, state, taskId) -> Mono.just(catalogExecutor.describe(decision, state)));
        configured.put(AgentRuntimeDecisionType.SESSION_SEARCH,
                (decision, state, taskId) -> sessionSearchExecutor.execute(decision, state)
                        .map(observation -> withContextReferenceDetails(observation, state)));
        configured.put(AgentRuntimeDecisionType.SKILL_VIEW, skillViewExecutor::execute);
        configured.put(AgentRuntimeDecisionType.MEMORY_PROPOSE, updateProposalExecutor::memoryPropose);
        configured.put(AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE,
                updateProposalExecutor::skillUpdatePropose);
        configured.put(AgentRuntimeDecisionType.CALL_AGENT, agentCallExecutor::execute);
        configured.put(AgentRuntimeDecisionType.DELEGATE_TASK, delegatedTaskExecutor::execute);
        configured.put(AgentRuntimeDecisionType.CALL_PIPELINE, pipelineExecutor::execute);
        configured.put(AgentRuntimeDecisionType.DETERMINISTIC_COMMAND,
                deterministicCommandExecutor::execute);
        configured.put(AgentRuntimeDecisionType.SOURCE_LIST, sourceCapabilityExecutor::execute);
        configured.put(AgentRuntimeDecisionType.SOURCE_RESOLVE, sourceCapabilityExecutor::execute);
        configured.put(AgentRuntimeDecisionType.SOURCE_READ, sourceCapabilityExecutor::execute);
        configured.put(AgentRuntimeDecisionType.SOURCE_SEARCH, sourceCapabilityExecutor::execute);
        configured.put(AgentRuntimeDecisionType.CALL_RAG,
                (decision, state, taskId) -> ragExecutor.execute(decision, state));
        configured.put(AgentRuntimeDecisionType.FINAL_ANSWER,
                (decision, state, taskId) -> Mono.just(finalAnswer(decision)));
        configured.put(AgentRuntimeDecisionType.CONTROLLED_STOP,
                (decision, state, taskId) -> Mono.just(controlledStop(decision)));
        this.executors = Collections.unmodifiableMap(configured);
    }

    RuntimeCapabilityExecutor find(AgentRuntimeDecisionType type) {
        return type == null ? null : executors.get(type);
    }

    Map<AgentRuntimeDecisionType, RuntimeCapabilityExecutor> snapshot() {
        return executors;
    }

    private AgentRuntimeObservation finalAnswer(AgentRuntimeDecision decision) {
        return new AgentRuntimeObservation(
                "FINAL_ANSWER",
                AgentRuntimeObservation.Status.SUCCESS,
                AgentRuntimeFinalAnswerArguments.answerFrom(decision),
                AgentRuntimeFinalAnswerDetails.planner().toMap()
        );
    }

    private AgentRuntimeObservation controlledStop(AgentRuntimeDecision decision) {
        return AgentRuntimeObservation.unsupported(
                "CONTROLLED_STOP",
                decision.rationale() == null
                        ? "Запрошена контролируемая остановка среды выполнения."
                        : decision.rationale()
        );
    }

    private AgentRuntimeObservation withContextReferenceDetails(
            AgentRuntimeObservation observation,
            AgentRuntimeState state
    ) {
        if (observation == null || state == null || state.context() == null
                || state.context().payload() == null) {
            return observation;
        }
        Object raw = state.context().payload().get(AgentTurnContextBuilder.CONTEXT_REFERENCES_KEY);
        if (!(raw instanceof AgentContextReferences references)) {
            return observation;
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.put("contextReferenceSetHash", references.referenceSetHash());
        details.put("contextReferenceCount", references.referenceCount());
        details.put("contextReferencesRawContentIncluded", false);
        return new AgentRuntimeObservation(
                observation.capabilityName(),
                observation.status(),
                observation.summary(),
                details,
                observation.messageRole(),
                observation.messageName(),
                observation.messageContent(),
                references.rawContentIncluded()
                        ? observation.plannerMessageContent()
                        : AgentRuntimeRedactor.redactText(observation.plannerMessageContent())
        );
    }
}
