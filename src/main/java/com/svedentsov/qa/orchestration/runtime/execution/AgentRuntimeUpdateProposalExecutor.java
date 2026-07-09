package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;

import com.svedentsov.qa.orchestration.runtime.AgentSkillLifecyclePolicy;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeIsolationEnvelope;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeUpdateProposalArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposal;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalRequest;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalType;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Исполняет возможность предложения изменений агентского режима.
 *
 * <p>Executor изолирует безопасное создание предложений на обновление памяти и
 * навыков: полезная нагрузка не раскрывается в трассе, временная память
 * отклоняется, а изменения навыков проходят политику жизненного цикла.</p>
 */
final class AgentRuntimeUpdateProposalExecutor {

    private final AgentRuntimeUpdateProposalService updateProposalService;
    private final AgentSkillLifecyclePolicy skillLifecyclePolicy = new AgentSkillLifecyclePolicy();

    AgentRuntimeUpdateProposalExecutor(AgentRuntimeUpdateProposalService updateProposalService) {
        this.updateProposalService = updateProposalService;
    }

    Mono<AgentRuntimeObservation> memoryPropose(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        if (updateProposalService == null) {
            return Mono.just(failure(
                    "MEMORY_PROPOSE",
                    "Сервис предложений обновления среды выполнения недоступен.",
                    AgentRuntimeUpdateProposalDetails.serviceUnavailable("MEMORY_PROPOSE").toMap()
            ));
        }
        AgentRuntimeUpdateProposalArguments arguments = AgentRuntimeUpdateProposalArguments.from(decision);
        Map<String, Object> payload = arguments.payload();
        if (updateProposalService.isTransientMemoryCandidate(payload)) {
            Map<String, Object> details = AgentRuntimeUpdateProposalDetails.transientMemoryCandidate(payload).toMap();
            return Mono.just(new AgentRuntimeObservation(
                    "MEMORY_PROPOSE",
                    AgentRuntimeObservation.Status.UNSUPPORTED,
                    "Временная запись памяти отклонена, предложение не создано.",
                    details,
                    "tool",
                    "MEMORY_PROPOSE",
                    "Временная запись памяти отклонена. Полезная нагрузка скрыта из трассы.",
                    "Временная запись памяти отклонена, потому что временные задачи и состояние текущего хода нельзя сохранять как память."
            ));
        }
        AgentRuntimeUpdateProposalRequest request = new AgentRuntimeUpdateProposalRequest(
                AgentRuntimeUpdateProposalType.MEMORY_UPDATE,
                state == null || state.request() == null ? null : state.request().sessionId(),
                taskId,
                "runtime-planner",
                arguments.memoryTargetRef(),
                arguments.memorySummary(),
                arguments.rationale(),
                payload,
                AgentRuntimeUpdateProposalDetails.request("MEMORY_PROPOSE", payload).toMap(),
                isolationEnvelope(state)
        );
        return updateProposalService.create(request)
                .map(proposal -> proposalCreatedObservation("MEMORY_PROPOSE", proposal))
                .onErrorResume(error -> Mono.just(failure(
                        "MEMORY_PROPOSE",
                        "Не удалось создать предложение по обновлению памяти.",
                        AgentRuntimeUpdateProposalDetails.creationError(error).toMap()
                )));
    }

    Mono<AgentRuntimeObservation> skillUpdatePropose(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        if (updateProposalService == null) {
            return Mono.just(failure(
                    "SKILL_UPDATE_PROPOSE",
                    "Сервис предложений обновления среды выполнения недоступен.",
                    AgentRuntimeUpdateProposalDetails.serviceUnavailable("SKILL_UPDATE_PROPOSE").toMap()
            ));
        }
        AgentRuntimeUpdateProposalArguments arguments = AgentRuntimeUpdateProposalArguments.from(decision);
        Map<String, Object> payload = arguments.payload();
        String targetRef = arguments.skillTargetRef();
        AgentSkillLifecyclePolicy.SkillWriteDecision lifecycleDecision = skillLifecyclePolicy.evaluateSkillUpdate(targetRef, payload);
        if (!lifecycleDecision.allowed()) {
            return Mono.just(new AgentRuntimeObservation(
                    "SKILL_UPDATE_PROPOSE",
                    AgentRuntimeObservation.Status.UNSUPPORTED,
                    "Обновление навыка отклонено политикой жизненного цикла.",
                    lifecycleDecision.details(),
                    "tool",
                    "SKILL_UPDATE_PROPOSE",
                    "Обновление навыка отклонено политикой жизненного цикла. Полезная нагрузка скрыта из трассы.",
                    "Обновление навыка отклонено: " + lifecycleDecision.reason() + ". Создай новое предложение для разрешенного навыка или запроси ручную проверку."
            ));
        }
        Map<String, Object> proposalDetails = AgentRuntimeUpdateProposalDetails
                .request("SKILL_UPDATE_PROPOSE", payload)
                .toMap();
        proposalDetails = new LinkedHashMap<>(proposalDetails);
        proposalDetails.putAll(lifecycleDecision.details());
        AgentRuntimeUpdateProposalRequest request = new AgentRuntimeUpdateProposalRequest(
                AgentRuntimeUpdateProposalType.SKILL_UPDATE,
                state == null || state.request() == null ? null : state.request().sessionId(),
                taskId,
                "runtime-planner",
                targetRef,
                arguments.skillSummary(),
                arguments.rationale(),
                payload,
                proposalDetails,
                isolationEnvelope(state)
        );
        return updateProposalService.create(request)
                .map(proposal -> proposalCreatedObservation("SKILL_UPDATE_PROPOSE", proposal, lifecycleDecision.details()))
                .onErrorResume(error -> Mono.just(failure(
                        "SKILL_UPDATE_PROPOSE",
                        "Не удалось создать предложение по обновлению навыка.",
                        AgentRuntimeUpdateProposalDetails.creationError(error).toMap()
                )));
    }

    private AgentRuntimeObservation proposalCreatedObservation(
            String capabilityName,
            AgentRuntimeUpdateProposal proposal
    ) {
        return proposalCreatedObservation(capabilityName, proposal, Map.of());
    }

    private AgentRuntimeObservation proposalCreatedObservation(
            String capabilityName,
            AgentRuntimeUpdateProposal proposal,
            Map<String, Object> extraDetails
    ) {
        Map<String, Object> details = AgentRuntimeUpdateProposalDetails.created(proposal).toMap();
        if (extraDetails != null && !extraDetails.isEmpty()) {
            details = new LinkedHashMap<>(details);
            details.putAll(extraDetails);
        }
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.SUCCESS,
                "Предложение по обновлению среды выполнения создано и ожидает проверки.",
                details,
                "tool",
                capabilityName,
                "Предложение по обновлению среды выполнения создано. Полезная нагрузка скрыта из трассы.",
                "Предложение по обновлению среды выполнения создано с id " + proposal.getId() + " и статусом " + proposal.getStatus() + "."
        );
    }

    private AgentRuntimeIsolationEnvelope isolationEnvelope(AgentRuntimeState state) {
        if (state == null || state.context() == null || state.context().payload() == null) {
            return null;
        }
        Object envelope = state.context().payload().get(AgentTurnContextBuilder.ISOLATION_ENVELOPE_KEY);
        return envelope instanceof AgentRuntimeIsolationEnvelope isolationEnvelope ? isolationEnvelope : null;
    }

    private AgentRuntimeObservation failure(String capabilityName, String summary, Map<String, Object> details) {
        return new AgentRuntimeObservation(
                capabilityName,
                AgentRuntimeObservation.Status.FAILURE,
                summary,
                details
        );
    }

}
