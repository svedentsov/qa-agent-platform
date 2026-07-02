package com.svedentsov.qa.orchestration.runtime;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalService;
import com.svedentsov.qa.orchestration.runtime.provider.AgentRuntimeProviderToolCallMetadata;
import com.svedentsov.qa.orchestration.runtime.proposal.AgentRuntimeUpdateProposalService;
import com.svedentsov.qa.skills.application.SkillRuntimeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Фасад исполнения решений, выбранных агентским планировщиком.
 *
 * <p>Класс связывает {@link AgentRuntimeDecisionType} с конкретными
 * сервисами-исполнителями: RAG, поиск по сессии, вызовы агентов, делегирование,
 * пайплайны, навыки, предложения изменений и действия, требующие подтверждения. Внутри должны
 * оставаться только маршрутизация, middleware, contract validation,
 * artifact wrapping и redaction. Доменная логика отдельной возможности
 * принадлежит соответствующему {@link RuntimeCapabilityExecutor}.</p>
 */
@Service
public class CapabilityExecutionEngine {

    private final AgentRuntimeCapabilityCatalogExecutor capabilityCatalogExecutor = new AgentRuntimeCapabilityCatalogExecutor();
    private final AgentRuntimeRagCapabilityExecutor ragCapabilityExecutor;
    private final AgentRuntimeSessionSearchExecutor sessionSearchExecutor;
    private final AgentRuntimePipelineExecutor pipelineExecutor;
    private final AgentRuntimeSkillViewExecutor skillViewExecutor;
    private final AgentRuntimeAgentCallExecutor agentCallExecutor;
    private final AgentRuntimeDelegatedTaskExecutor delegatedTaskExecutor;
    private final AgentRuntimeUpdateProposalExecutor updateProposalExecutor;
    private final AgentRuntimeApprovalObservationFactory approvalObservationFactory;
    private final AgentRuntimeCapabilityContractValidator capabilityContractValidator = new AgentRuntimeCapabilityContractValidator();
    private final Map<AgentRuntimeDecisionType, RuntimeCapabilityExecutor> executors;
    private final List<AgentRuntimeMiddleware> middlewares;
    private final AgentRuntimeObservationArtifactService observationArtifactService;

    @Autowired
    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService,
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeApprovalService approvalService,
            AgentSessionMemoryVectorService sessionMemoryVectorService,
            List<AgentRuntimeMiddleware> middlewares,
            AgentRuntimeArtifactStore artifactStore
    ) {
        this.ragCapabilityExecutor = new AgentRuntimeRagCapabilityExecutor(ragService);
        this.skillViewExecutor = new AgentRuntimeSkillViewExecutor(skillRuntimeService);
        this.approvalObservationFactory = new AgentRuntimeApprovalObservationFactory(approvalService);
        this.sessionSearchExecutor = new AgentRuntimeSessionSearchExecutor(chatMessageRepository, sessionMemoryVectorService);
        this.pipelineExecutor = new AgentRuntimePipelineExecutor(
                orchestratorService,
                approvalObservationFactory::approvalRequiredObservation,
                this::runtimeContext,
                approvalObservationFactory::approvalExecutionObservation
        );
        this.agentCallExecutor = new AgentRuntimeAgentCallExecutor(
                orchestratorService,
                customAgentRuntimeService,
                approvalObservationFactory::approvalRequiredObservation,
                this::runtimeContext,
                approvalObservationFactory::approvalExecutionObservation
        );
        this.delegatedTaskExecutor = new AgentRuntimeDelegatedTaskExecutor(
                subtaskService,
                approvalObservationFactory::approvalRequiredObservation,
                approvalObservationFactory::approvalExecutionObservation
        );
        this.updateProposalExecutor = new AgentRuntimeUpdateProposalExecutor(updateProposalService);
        this.executors = runtimeExecutors();
        this.middlewares = List.copyOf(middlewares == null ? List.of() : middlewares);
        this.observationArtifactService = new AgentRuntimeObservationArtifactService(artifactStore);
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService,
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeApprovalService approvalService,
            AgentSessionMemoryVectorService sessionMemoryVectorService,
            List<AgentRuntimeMiddleware> middlewares
    ) {
        this(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService,
                sessionMemoryVectorService,
                middlewares,
                null
        );
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService,
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeApprovalService approvalService,
            AgentSessionMemoryVectorService sessionMemoryVectorService
    ) {
        this(
                orchestratorService,
                ragService,
                customAgentRuntimeService,
                subtaskService,
                skillRuntimeService,
                updateProposalService,
                chatMessageRepository,
                approvalService,
                sessionMemoryVectorService,
                List.of(),
                null
        );
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService,
            ChatMessageRepository chatMessageRepository
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, skillRuntimeService, updateProposalService, chatMessageRepository, null, null);
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService,
            ChatMessageRepository chatMessageRepository,
            AgentRuntimeApprovalService approvalService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, skillRuntimeService, updateProposalService, chatMessageRepository, approvalService, null);
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService,
            ChatMessageRepository chatMessageRepository,
            AgentSessionMemoryVectorService sessionMemoryVectorService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, skillRuntimeService, updateProposalService, chatMessageRepository, null, sessionMemoryVectorService);
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, skillRuntimeService, null, null, null, null);
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, skillRuntimeService, updateProposalService, null, null, null);
    }

    public CapabilityExecutionEngine(
            AgentOrchestratorService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, null, null, null, null, null);
    }

    /**
     * Выполняет обычное runtime-решение и возвращает наблюдение для следующего
     * шага планировщика.
     *
     * <p>Все результаты проходят через middleware и post-processing, включая
     * метаданные инструментов провайдера, очистку и вывод через артефакты для больших
     * ответов. Действия с побочными эффектами должны либо требовать approval,
     * либо явно возвращать контролируемое наблюдение об отказе.</p>
     */
    public Mono<AgentRuntimeObservation> execute(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        if (decision == null) {
            return Mono.just(failure(
                    "runtime",
                    "Решение агентского режима отсутствует.",
                    AgentCapabilityExecutionFailureDetails.empty().toMap()
            ));
        }
        Optional<AgentRuntimeObservation> contractFailure = capabilityContractValidator.validate(decision, state);
        if (contractFailure.isPresent()) {
            return executeThroughMiddleware(decision, state, taskId, () -> Mono.just(contractFailure.get())
                    .map(observation -> providerToolObservation(observation, decision)));
        }
        Mono<AgentRuntimeObservation> execution = executeDecision(decision, state, taskId);
        return executeThroughMiddleware(decision, state, taskId, () -> execution.map(observation -> providerToolObservation(observation, decision)));
    }

    private Map<AgentRuntimeDecisionType, RuntimeCapabilityExecutor> runtimeExecutors() {
        EnumMap<AgentRuntimeDecisionType, RuntimeCapabilityExecutor> configured = new EnumMap<>(AgentRuntimeDecisionType.class);
        configured.put(AgentRuntimeDecisionType.CAPABILITY_SEARCH, (decision, state, taskId) -> Mono.just(capabilityCatalogExecutor.search(decision, state)));
        configured.put(AgentRuntimeDecisionType.CAPABILITY_DESCRIBE, (decision, state, taskId) -> Mono.just(capabilityCatalogExecutor.describe(decision, state)));
        configured.put(AgentRuntimeDecisionType.SESSION_SEARCH, (decision, state, taskId) -> executeSessionSearch(decision, state)
                .map(observation -> withContextReferenceDetails(observation, state)));
        configured.put(AgentRuntimeDecisionType.SKILL_VIEW, skillViewExecutor::execute);
        configured.put(AgentRuntimeDecisionType.MEMORY_PROPOSE, updateProposalExecutor::memoryPropose);
        configured.put(AgentRuntimeDecisionType.SKILL_UPDATE_PROPOSE, updateProposalExecutor::skillUpdatePropose);
        configured.put(AgentRuntimeDecisionType.CALL_AGENT, agentCallExecutor::execute);
        configured.put(AgentRuntimeDecisionType.DELEGATE_TASK, delegatedTaskExecutor::execute);
        configured.put(AgentRuntimeDecisionType.CALL_PIPELINE, pipelineExecutor::execute);
        configured.put(AgentRuntimeDecisionType.CALL_RAG, (decision, state, taskId) -> ragCapabilityExecutor.execute(decision, state));
        configured.put(AgentRuntimeDecisionType.FINAL_ANSWER, (decision, state, taskId) -> Mono.just(finalAnswerObservation(decision)));
        configured.put(AgentRuntimeDecisionType.FALLBACK_TO_WORKFLOW, (decision, state, taskId) -> Mono.just(fallbackObservation(decision)));
        return Collections.unmodifiableMap(configured);
    }

    private Mono<AgentRuntimeObservation> executeDecision(AgentRuntimeDecision decision, AgentRuntimeState state, UUID taskId) {
        RuntimeCapabilityExecutor executor = executors.get(decision.type());
        if (executor == null) {
            return Mono.just(failure(
                    decision.type().name(),
                    "Для типа решения агентского режима не настроен исполнитель.",
                    AgentCapabilityExecutionFailureDetails.unsupportedDecision(decision.type()).toMap()
            ));
        }
        return executor.execute(decision, state, taskId);
    }

    private AgentRuntimeObservation finalAnswerObservation(AgentRuntimeDecision decision) {
        return new AgentRuntimeObservation(
                "FINAL_ANSWER",
                AgentRuntimeObservation.Status.SUCCESS,
                AgentRuntimeFinalAnswerArguments.answerFrom(decision),
                AgentRuntimeFinalAnswerDetails.planner().toMap()
        );
    }

    private AgentRuntimeObservation fallbackObservation(AgentRuntimeDecision decision) {
        return AgentRuntimeObservation.unsupported(
                "FALLBACK_TO_WORKFLOW",
                decision.rationale() == null ? "Запрошен резервный сценарий." : decision.rationale()
        );
    }

    /**
     * Возобновляет исполнение решения после подтверждения пользователя.
     *
     * <p>Метод разрешен только для вызовов возможностей с потенциальным побочным
     * эффектом. Он обязан сохранить происхождение подтверждения и контрольную точку побочного эффекта
     * в наблюдении, чтобы UI и trajectory могли доказать, что действие было
     * выполнено после подтверждения, а не до него.</p>
     */
    public Mono<AgentRuntimeObservation> executeApproved(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            String approvalId
    ) {
        if (decision == null) {
            return Mono.just(failure(
                    "runtime",
                    "Подтвержденное решение агентского режима отсутствует.",
                    AgentCapabilityExecutionFailureDetails.approvedDecisionMissing(approvalId).toMap()
            ));
        }
        Optional<AgentRuntimeObservation> contractFailure = capabilityContractValidator.validate(decision, state);
        if (contractFailure.isPresent()) {
            return executeThroughMiddleware(decision, state, taskId, () -> Mono.just(contractFailure.get())
                    .map(observation -> providerToolObservation(observation, decision)));
        }
        Mono<AgentRuntimeObservation> execution = switch (decision.type()) {
            case CALL_AGENT -> agentCallExecutor.execute(decision, state, taskId, true, approvalId);
            case DELEGATE_TASK -> delegatedTaskExecutor.execute(decision, state, taskId, true, approvalId);
            case CALL_PIPELINE -> pipelineExecutor.execute(decision, state, taskId, true, approvalId);
            default -> Mono.just(failure(
                    decision.type().name(),
                    "Возобновление после подтверждения поддерживает только вызовы возможностей с побочным эффектом.",
                    AgentCapabilityExecutionFailureDetails.approvedUnsupported(approvalId, decision.type()).toMap()
            ));
        };
        return executeThroughMiddleware(decision, state, taskId, () -> execution.map(observation -> providerToolObservation(observation, decision)));
    }

    private Mono<AgentRuntimeObservation> executeThroughMiddleware(
            AgentRuntimeDecision decision,
            AgentRuntimeState state,
            UUID taskId,
            AgentRuntimeMiddleware.RuntimeCapabilityExecution execution
    ) {
        AgentRuntimeMiddleware.RuntimeCapabilityExecution chain = execution;
        List<AgentRuntimeMiddleware> reversed = new ArrayList<>(middlewares);
        Collections.reverse(reversed);
        for (AgentRuntimeMiddleware middleware : reversed) {
            AgentRuntimeMiddleware.RuntimeCapabilityExecution next = chain;
            chain = () -> middleware.aroundCapabilityCall(decision, state, taskId, next);
        }
        return chain.execute()
                .map(this::withMiddlewareTrace)
                .map(observation -> observationArtifactService.withArtifactBackedOutput(observation, state));
    }

    private AgentRuntimeObservation withMiddlewareTrace(AgentRuntimeObservation observation) {
        if (middlewares.isEmpty() || observation == null) {
            return observation;
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.put("middlewareTrace", AgentRuntimeMiddlewareTraceDetails.from(middlewares).toMap());
        return new AgentRuntimeObservation(
                observation.capabilityName(),
                observation.status(),
                observation.summary(),
                details,
                observation.messageRole(),
                observation.messageName(),
                observation.messageContent(),
                observation.plannerMessageContent()
        );
    }

    private Mono<AgentRuntimeObservation> executeSessionSearch(AgentRuntimeDecision decision, AgentRuntimeState state) {
        return sessionSearchExecutor.execute(decision, state);
    }

    private AgentRuntimeObservation withContextReferenceDetails(AgentRuntimeObservation observation, AgentRuntimeState state) {
        if (observation == null || state == null || state.context() == null || state.context().payload() == null) {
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

    private AgentContext runtimeContext(AgentContext context, AgentRuntimeDecision decision, UUID taskId) {
        AgentRuntimeDecisionArgumentsSnapshot arguments = AgentRuntimeDecisionArgumentsSnapshot.from(decision);
        Map<String, Object> payload = new LinkedHashMap<>(context == null ? Map.of() : context.payload());
        payload.put(AgentRuntimeContextKeys.AGENT_RUNTIME_DECISION, AgentRuntimeDecisionContextDetails.from(decision).toMap());
        payload.put(AgentRuntimeContextKeys.RUNTIME_ARGUMENTS, arguments.values());
        if (taskId != null) {
            payload.put(AgentRuntimeContextKeys.TASK_ID, taskId);
        }
        arguments.values().forEach(payload::putIfAbsent);
        AgentRuntimeRequestPayloadDefaults.applyTypedRequestDefaults(payload, decision);
        if (context == null) {
            return new AgentContext(taskId, null, payload);
        }
        UUID executionId = taskId != null ? taskId : context.sessionId();
        return new AgentContext(executionId, context.traceId(), payload);
    }

    private AgentRuntimeObservation providerToolObservation(
            AgentRuntimeObservation observation,
            AgentRuntimeDecision decision
    ) {
        if (observation == null || decision == null) {
            return observation;
        }
        Map<String, Object> details = new LinkedHashMap<>(observation.details());
        details.putAll(AgentRuntimeProviderToolCallMetadata.from(decision).toMap());
        if (details.equals(observation.details())) {
            return observation;
        }
        return new AgentRuntimeObservation(
                observation.capabilityName(),
                observation.status(),
                observation.summary(),
                details,
                observation.messageRole(),
                observation.messageName(),
                observation.messageContent(),
                observation.plannerMessageContent()
        );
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
