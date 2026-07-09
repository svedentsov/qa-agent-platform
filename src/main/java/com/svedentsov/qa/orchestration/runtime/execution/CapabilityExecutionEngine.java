package com.svedentsov.qa.orchestration.runtime.execution;

import com.svedentsov.qa.orchestration.runtime.AgentTurnContextBuilder;

import com.svedentsov.qa.orchestration.runtime.AgentSubtaskService;

import com.svedentsov.qa.orchestration.runtime.AgentSessionMemoryVectorService;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeState;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRequestPayloadDefaults;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRagService;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeObservation;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeModePolicyEnforcer;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeMiddleware;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeContextKeys;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeArtifactStore;

import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;

import com.svedentsov.qa.orchestration.runtime.command.AgentRuntimeDeterministicCommandExecutor;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeFinalAnswerArguments;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionArgumentsSnapshot;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecisionType;

import com.svedentsov.qa.orchestration.runtime.decision.AgentRuntimeDecision;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.builder.application.CustomAgentRuntimeService;
import com.svedentsov.qa.chat.domain.ChatMessageRepository;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.runtime.command.DeterministicCommandRouter;
import com.svedentsov.qa.orchestration.runtime.approval.AgentRuntimeApprovalService;
import com.svedentsov.qa.orchestration.runtime.mode.AgentRuntimeModeMetrics;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final String UUID_REGEX = "[0-9a-f]{8}-[0-9a-f]{4}-[1-5][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
    private static final Pattern UUID_PATTERN = Pattern.compile(UUID_REGEX, Pattern.CASE_INSENSITIVE);
    private static final Pattern TMS_TEST_CASE_URL_ID_PATTERN = Pattern.compile(
            "(?i)(?:/api/v1/tms/test-cases|/tms)/(" + UUID_REGEX + ")(?:/(?:edit|view))?"
    );
    private static final Pattern TMS_TEST_CASE_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:test\\s*[- ]?case|testcase|tms\\s+case|tc|тест[\\s\\-‑]*кейс\\S*|тест\\S*)"
                    + "[\\s ]*(?:#|id|№|номер)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern TMS_PROJECT_TEXT_ID_PATTERN = Pattern.compile(
            "(?iU)(?:project(?:\\s+id)?|projectId|проект\\S*)"
                    + "[\\s ]*(?:#|id|№|:|=)?[\\s ]*(" + UUID_REGEX + ")"
    );
    private static final Pattern ARCH_PRINCIPLES_ASSIGNMENT_PATTERN = Pattern.compile(
            "(?is)(?:architecturePrinciples|architecture\\s+principles)\\s*[:=]\\s*"
                    + "(?:\"([^\"]+)\"|'([^']+)'|([^\\r\\n]+?)(?=\\s*(?:;\\s*(?:changedFiles|newRef)|$)))"
    );
    private static final Pattern ARCH_CHANGED_FILES_ASSIGNMENT_PATTERN = Pattern.compile(
            "(?is)(?:changedFiles|changed\\s+files)\\s*[:=]\\s*\\[(.*?)]"
    );
    private static final Pattern ARCH_CHANGED_FILE_ITEM_PATTERN = Pattern.compile(
            "\"([^\"]+)\"|'([^']+)'|([^,\\]\\s][^,\\]]*)"
    );
    private static final Pattern ARCH_NEW_REF_ASSIGNMENT_PATTERN = Pattern.compile(
            "(?is)(?:newRef|new\\s+ref|ref)\\s*[:=]\\s*(?:\"([^\"]+)\"|'([^']+)'|([^;\\s]+))"
    );
    private static final Pattern GEO_LEGAL_JURISDICTION_ASSIGNMENT_PATTERN = Pattern.compile(
            "(?is)(?:jurisdiction|legal\\s+jurisdiction)\\s*[:=]\\s*"
                    + "(?:\"([^\"]+)\"|'([^']+)'|([^\\r\\n;]+))"
    );

    private final AgentRuntimeCapabilityCatalogExecutor capabilityCatalogExecutor = new AgentRuntimeCapabilityCatalogExecutor();
    private final AgentRuntimeRagCapabilityExecutor ragCapabilityExecutor;
    private final AgentRuntimeSessionSearchExecutor sessionSearchExecutor;
    private final AgentRuntimePipelineExecutor pipelineExecutor;
    private final AgentRuntimeSkillViewExecutor skillViewExecutor;
    private final AgentRuntimeAgentCallExecutor agentCallExecutor;
    private final AgentRuntimeDelegatedTaskExecutor delegatedTaskExecutor;
    private AgentRuntimeDeterministicCommandExecutor deterministicCommandExecutor;
    private final AgentRuntimeUpdateProposalExecutor updateProposalExecutor;
    private final AgentRuntimeApprovalObservationFactory approvalObservationFactory;
    private final AgentRuntimeCapabilityContractValidator capabilityContractValidator = new AgentRuntimeCapabilityContractValidator();
    private AgentWorkflowProperties runtimeModeWorkflowProperties = new AgentWorkflowProperties();
    private AgentRuntimeModeMetrics runtimeModeMetrics = AgentRuntimeModeMetrics.noop();
    private AgentRuntimeModePolicyEnforcer modePolicyEnforcer =
            new AgentRuntimeModePolicyEnforcer(runtimeModeWorkflowProperties, runtimeModeMetrics);
    private final Map<AgentRuntimeDecisionType, RuntimeCapabilityExecutor> executors;
    private final List<AgentRuntimeMiddleware> middlewares;
    private final AgentRuntimeObservationArtifactService observationArtifactService;

    @Autowired
    public CapabilityExecutionEngine(
            AgentPipelineExecutionService orchestratorService,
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
        this.deterministicCommandExecutor = deterministicCommandExecutor(null);
        this.updateProposalExecutor = new AgentRuntimeUpdateProposalExecutor(updateProposalService);
        this.executors = runtimeExecutors();
        this.middlewares = List.copyOf(middlewares == null ? List.of() : middlewares);
        this.observationArtifactService = new AgentRuntimeObservationArtifactService(artifactStore);
    }

    public CapabilityExecutionEngine(
            AgentPipelineExecutionService orchestratorService,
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
            AgentPipelineExecutionService orchestratorService,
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
            AgentPipelineExecutionService orchestratorService,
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
            AgentPipelineExecutionService orchestratorService,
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
            AgentPipelineExecutionService orchestratorService,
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
            AgentPipelineExecutionService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, skillRuntimeService, null, null, null, null);
    }

    public CapabilityExecutionEngine(
            AgentPipelineExecutionService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService,
            SkillRuntimeService skillRuntimeService,
            AgentRuntimeUpdateProposalService updateProposalService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, skillRuntimeService, updateProposalService, null, null, null);
    }

    public CapabilityExecutionEngine(
            AgentPipelineExecutionService orchestratorService,
            AgentRuntimeRagService ragService,
            CustomAgentRuntimeService customAgentRuntimeService,
            AgentSubtaskService subtaskService
    ) {
        this(orchestratorService, ragService, customAgentRuntimeService, subtaskService, null, null, null, null, null);
    }

    @Autowired(required = false)
    void configureRuntimeModePolicy(AgentWorkflowProperties workflowProperties) {
        this.runtimeModeWorkflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        rebuildRuntimeModeEnforcer();
    }

    @Autowired(required = false)
    void configureRuntimeModeMetrics(AgentRuntimeModeMetrics runtimeModeMetrics) {
        this.runtimeModeMetrics = runtimeModeMetrics == null ? AgentRuntimeModeMetrics.noop() : runtimeModeMetrics;
        this.approvalObservationFactory.configureRuntimeModeMetrics(this.runtimeModeMetrics);
        rebuildRuntimeModeEnforcer();
    }

    @Autowired(required = false)
    void configureDeterministicCommandRouter(DeterministicCommandRouter commandRouter) {
        this.deterministicCommandExecutor = deterministicCommandExecutor(commandRouter);
    }

    private void rebuildRuntimeModeEnforcer() {
        this.modePolicyEnforcer = new AgentRuntimeModePolicyEnforcer(runtimeModeWorkflowProperties, runtimeModeMetrics);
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
        Optional<AgentRuntimeObservation> modeFailure = modePolicyEnforcer.validate(decision, state);
        if (modeFailure.isPresent()) {
            return executeThroughMiddleware(decision, state, taskId, () -> Mono.just(modeFailure.get())
                    .map(observation -> providerToolObservation(observation, decision)));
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
        configured.put(AgentRuntimeDecisionType.DETERMINISTIC_COMMAND,
                (decision, state, taskId) -> deterministicCommandExecutor.execute(decision, state, taskId));
        configured.put(AgentRuntimeDecisionType.CALL_RAG, (decision, state, taskId) -> ragCapabilityExecutor.execute(decision, state));
        configured.put(AgentRuntimeDecisionType.FINAL_ANSWER, (decision, state, taskId) -> Mono.just(finalAnswerObservation(decision)));
        configured.put(AgentRuntimeDecisionType.CONTROLLED_STOP, (decision, state, taskId) -> Mono.just(controlledStopObservation(decision)));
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

    private AgentRuntimeObservation controlledStopObservation(AgentRuntimeDecision decision) {
        return AgentRuntimeObservation.unsupported(
                "CONTROLLED_STOP",
                decision.rationale() == null ? "Запрошена контролируемая остановка runtime." : decision.rationale()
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
        Optional<AgentRuntimeObservation> modeFailure = modePolicyEnforcer.validate(decision, state);
        if (modeFailure.isPresent()) {
            return executeThroughMiddleware(decision, state, taskId, () -> Mono.just(modeFailure.get())
                    .map(observation -> providerToolObservation(observation, decision)));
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
            case DETERMINISTIC_COMMAND -> deterministicCommandExecutor.executeApproved(decision, state, taskId, approvalId);
            default -> Mono.just(failure(
                    decision.type().name(),
                    "Возобновление после подтверждения поддерживает только вызовы возможностей с побочным эффектом.",
                    AgentCapabilityExecutionFailureDetails.approvedUnsupported(approvalId, decision.type()).toMap()
            ));
        };
        return executeThroughMiddleware(decision, state, taskId, () -> execution.map(observation -> providerToolObservation(observation, decision)));
    }

    private AgentRuntimeDeterministicCommandExecutor deterministicCommandExecutor(DeterministicCommandRouter commandRouter) {
        return new AgentRuntimeDeterministicCommandExecutor(
                commandRouter,
                approvalObservationFactory::approvalRequiredObservation,
                approvalObservationFactory::approvalExecutionObservation
        );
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
        applyTmsTestCaseAgentDefaults(payload, decision);
        applyArchConsistencyAgentDefaults(payload, decision);
        applyPerformancePredictorAgentDefaults(payload, decision);
        applyGeoLegalNavigatorAgentDefaults(payload, decision);
        applySprintPlannerAgentDefaults(payload, decision);
        if (context == null) {
            return new AgentContext(taskId, null, payload);
        }
        UUID executionId = taskId != null ? taskId : context.sessionId();
        return new AgentContext(executionId, context.traceId(), payload);
    }

    private void applyTmsTestCaseAgentDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        String target = decision == null ? null : decision.target();
        if (payload == null || !isTmsTestCaseAgent(target)) {
            return;
        }
        if (!hasText(payload.get("projectId"))) {
            firstProjectId(payload).ifPresent(projectId -> payload.put("projectId", projectId));
        }
        if (!hasText(payload.get("testCaseId")) && !isProjectScopedCreationAgent(target)) {
            firstTestCaseId(payload).ifPresent(testCaseId -> payload.put("testCaseId", testCaseId));
        }
    }

    private boolean isTmsTestCaseAgent(String target) {
        if (!hasText(target)) {
            return false;
        }
        String normalized = target.toLowerCase();
        return normalized.contains("test-case") || normalized.equals("tms-chat");
    }

    private boolean isProjectScopedCreationAgent(String target) {
        if (!hasText(target)) {
            return false;
        }
        String normalized = target.toLowerCase();
        return normalized.contains("test-case-draft-generator")
                || normalized.contains("enhanced-test-case-generation")
                || normalized.equals("test-case-generator");
    }

    private void applyArchConsistencyAgentDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        String target = decision == null ? null : decision.target();
        if (payload == null || !isArchConsistencyMapper(target)) {
            return;
        }
        if (!hasText(payload.get("architecturePrinciples"))) {
            firstArchitecturePrinciples(payload).ifPresent(principles -> payload.put("architecturePrinciples", principles));
        }
        List<String> changedFiles = stringListValue(payload.get("changedFiles"));
        if (!changedFiles.isEmpty()) {
            payload.put("changedFiles", changedFiles);
        } else {
            firstChangedFiles(payload).ifPresent(files -> payload.put("changedFiles", files));
        }
        if (!hasText(payload.get("newRef"))) {
            firstNewRef(payload).ifPresent(ref -> payload.put("newRef", ref));
        }
    }

    private boolean isArchConsistencyMapper(String target) {
        return hasText(target) && "arch-consistency-mapper".equalsIgnoreCase(String.valueOf(target).trim());
    }

    private void applyPerformancePredictorAgentDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        String target = decision == null ? null : decision.target();
        if (payload == null || !isPerformancePredictor(target)) {
            return;
        }
        List<String> changedFiles = stringListValue(payload.get("changedFiles"));
        if (!changedFiles.isEmpty()) {
            payload.put("changedFiles", changedFiles);
        } else {
            firstChangedFiles(payload).ifPresent(files -> payload.put("changedFiles", files));
        }
        if (!hasText(payload.get("newRef"))) {
            firstNewRef(payload).ifPresent(ref -> payload.put("newRef", ref));
        }
    }

    private boolean isPerformancePredictor(String target) {
        return hasText(target) && "performance-predictor".equalsIgnoreCase(String.valueOf(target).trim());
    }

    private void applyGeoLegalNavigatorAgentDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        String target = decision == null ? null : decision.target();
        if (payload == null || !isGeoLegalNavigator(target)) {
            return;
        }
        if (!hasText(payload.get("jurisdiction"))) {
            firstGeoLegalJurisdiction(payload).ifPresent(jurisdiction -> payload.put("jurisdiction", jurisdiction));
        }
        List<String> changedFiles = stringListValue(payload.get("changedFiles"));
        if (!changedFiles.isEmpty()) {
            payload.put("changedFiles", changedFiles);
        } else {
            firstChangedFiles(payload).ifPresent(files -> payload.put("changedFiles", files));
        }
        if (!hasText(payload.get("newRef"))) {
            firstNewRef(payload).ifPresent(ref -> payload.put("newRef", ref));
        }
    }

    private boolean isGeoLegalNavigator(String target) {
        return hasText(target) && "geo-legal-navigator".equalsIgnoreCase(String.valueOf(target).trim());
    }

    private void applySprintPlannerAgentDefaults(Map<String, Object> payload, AgentRuntimeDecision decision) {
        String target = decision == null ? null : decision.target();
        if (payload == null || !isSprintPlanner(target) || payload.containsKey("bugPatternReport")) {
            return;
        }
        Map<String, Object> report = new LinkedHashMap<>();
        if (hasText(payload.get("summary"))) {
            report.put("summary", String.valueOf(payload.get("summary")).trim());
        }
        if (payload.get("clusters") instanceof List<?> clusters && !clusters.isEmpty()) {
            report.put("clusters", clusters);
        }
        if (payload.get("recommendedFocus") instanceof List<?> focus && !focus.isEmpty()) {
            report.put("recommendedFocus", focus);
        }
        if (!report.isEmpty()) {
            payload.put("bugPatternReport", report);
        }
    }

    private boolean isSprintPlanner(String target) {
        return hasText(target) && "sprint-planner".equalsIgnoreCase(String.valueOf(target).trim());
    }

    private Optional<String> firstArchitecturePrinciples(Map<String, Object> payload) {
        for (String text : runtimeTextCandidates(payload)) {
            Matcher matcher = ARCH_PRINCIPLES_ASSIGNMENT_PATTERN.matcher(text);
            if (matcher.find()) {
                String value = firstNonBlankGroup(matcher, 1, 2, 3);
                if (hasText(value)) {
                    return Optional.of(value.trim());
                }
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstGeoLegalJurisdiction(Map<String, Object> payload) {
        for (String text : runtimeTextCandidates(payload)) {
            Matcher matcher = GEO_LEGAL_JURISDICTION_ASSIGNMENT_PATTERN.matcher(text);
            if (matcher.find()) {
                String value = firstNonBlankGroup(matcher, 1, 2, 3);
                if (hasText(value)) {
                    return Optional.of(value.trim());
                }
            }
        }
        return Optional.empty();
    }

    private Optional<List<String>> firstChangedFiles(Map<String, Object> payload) {
        for (String text : runtimeTextCandidates(payload)) {
            Matcher matcher = ARCH_CHANGED_FILES_ASSIGNMENT_PATTERN.matcher(text);
            if (matcher.find()) {
                List<String> files = fileListFromText(matcher.group(1));
                if (!files.isEmpty()) {
                    return Optional.of(files);
                }
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstNewRef(Map<String, Object> payload) {
        Optional<String> direct = Optional.ofNullable(payload.get("ref"))
                .map(String::valueOf)
                .map(String::trim)
                .filter(value -> !value.isBlank());
        if (direct.isPresent()) {
            return direct;
        }
        for (String text : runtimeTextCandidates(payload)) {
            Matcher matcher = ARCH_NEW_REF_ASSIGNMENT_PATTERN.matcher(text);
            if (matcher.find()) {
                String value = firstNonBlankGroup(matcher, 1, 2, 3);
                if (hasText(value)) {
                    return Optional.of(value.trim());
                }
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstTestCaseId(Map<String, Object> payload) {
        Optional<String> direct = parseUuidValue(payload.get("testCaseId"))
                .or(() -> parseUuidValue(payload.get("tmsTestCaseId")));
        if (direct.isPresent()) {
            return direct;
        }
        List<String> candidates = runtimeTextCandidates(payload);
        return firstPatternUuid(TMS_TEST_CASE_URL_ID_PATTERN, candidates)
                .or(() -> firstPatternUuid(TMS_TEST_CASE_TEXT_ID_PATTERN, candidates))
                .or(() -> firstOnlyUuid(candidates));
    }

    private Optional<String> firstProjectId(Map<String, Object> payload) {
        Optional<String> direct = parseUuidValue(payload.get("projectId"))
                .or(() -> parseUuidValue(payload.get("tmsProjectId")));
        if (direct.isPresent()) {
            return direct;
        }
        return firstPatternUuid(TMS_PROJECT_TEXT_ID_PATTERN, runtimeTextCandidates(payload));
    }

    private List<String> runtimeTextCandidates(Map<String, Object> payload) {
        List<String> candidates = new ArrayList<>();
        addTextCandidate(candidates, payload.get("query"));
        addTextCandidate(candidates, payload.get("task"));
        addTextCandidate(candidates, payload.get("userQuery"));
        addTextCandidate(candidates, payload.get("question"));
        addNestedTextCandidates(candidates, payload.get(AgentRuntimeContextKeys.RUNTIME_ARGUMENTS));
        addNestedTextCandidates(candidates, payload.get("context"));
        return candidates;
    }

    private void addNestedTextCandidates(List<String> candidates, Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return;
        }
        addTextCandidate(candidates, map.get("query"));
        addTextCandidate(candidates, map.get("task"));
        addTextCandidate(candidates, map.get("userQuery"));
        addTextCandidate(candidates, map.get("question"));
        addTextCandidate(candidates, map.get("subtask"));
    }

    private void addTextCandidate(List<String> candidates, Object value) {
        if (!hasText(value)) {
            return;
        }
        String text = String.valueOf(value).trim();
        if (!candidates.contains(text)) {
            candidates.add(text);
        }
    }

    private List<String> stringListValue(Object value) {
        if (value instanceof List<?> list) {
            return list.stream()
                    .filter(this::hasText)
                    .map(String::valueOf)
                    .map(String::trim)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (hasText(value)) {
            String text = String.valueOf(value).trim();
            if (text.startsWith("[") && text.endsWith("]")) {
                return fileListFromText(text.substring(1, text.length() - 1));
            }
            return List.of(text);
        }
        return List.of();
    }

    private List<String> fileListFromText(String text) {
        if (!hasText(text)) {
            return List.of();
        }
        List<String> files = new ArrayList<>();
        Matcher matcher = ARCH_CHANGED_FILE_ITEM_PATTERN.matcher(text);
        while (matcher.find()) {
            String value = firstNonBlankGroup(matcher, 1, 2, 3);
            if (hasText(value)) {
                String file = value.trim();
                if (!files.contains(file)) {
                    files.add(file);
                }
            }
        }
        return files;
    }

    private String firstNonBlankGroup(Matcher matcher, int... groups) {
        if (matcher == null || groups == null) {
            return null;
        }
        for (int group : groups) {
            String value = matcher.group(group);
            if (hasText(value)) {
                return value;
            }
        }
        return null;
    }

    private Optional<String> firstPatternUuid(Pattern pattern, List<String> candidates) {
        if (pattern == null || candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        for (String text : candidates) {
            if (!hasText(text)) {
                continue;
            }
            Matcher matcher = pattern.matcher(text);
            if (matcher.find()) {
                return parseUuidValue(matcher.group(1));
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstOnlyUuid(List<String> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        for (String text : candidates) {
            Optional<String> uuid = onlyUuid(text);
            if (uuid.isPresent()) {
                return uuid;
            }
        }
        return Optional.empty();
    }

    private Optional<String> onlyUuid(String text) {
        Matcher matcher = UUID_PATTERN.matcher(text);
        String found = null;
        int count = 0;
        while (matcher.find()) {
            count++;
            if (count > 1) {
                return Optional.empty();
            }
            found = matcher.group();
        }
        return parseUuidValue(found);
    }

    private Optional<String> parseUuidValue(Object value) {
        if (value instanceof UUID uuid) {
            return Optional.of(uuid.toString());
        }
        if (!hasText(value)) {
            return Optional.empty();
        }
        String text = String.valueOf(value).trim();
        if (!UUID_PATTERN.matcher(text).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(text).toString());
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    private boolean hasText(Object value) {
        return value != null && !String.valueOf(value).isBlank();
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
