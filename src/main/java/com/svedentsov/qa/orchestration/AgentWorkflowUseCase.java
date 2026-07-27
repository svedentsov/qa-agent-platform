package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.orchestration.config.AgentWorkflowProperties;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnWriteResult;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.orchestration.determinism.OrchestrationIdSource;
import com.svedentsov.qa.orchestration.determinism.OrchestrationTimeSource;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import com.svedentsov.qa.orchestration.runtime.*;
import com.svedentsov.qa.orchestration.runtime.command.MultilingualDeterministicCommandParser;
import com.svedentsov.qa.orchestration.runtime.command.UnsupportedKnowledgeMutationPolicy;
import com.svedentsov.qa.orchestration.runtime.evidence.DirectRagEvidenceCommitService;
import com.svedentsov.qa.orchestration.runtime.source.AcceptedTurnSourceContext;
import com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException;
import com.svedentsov.qa.orchestration.runtime.transcript.AgentRuntimeTranscriptService;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import com.svedentsov.qa.rag.fast.FastRagFileInventoryIntent;
import com.svedentsov.qa.rag.fast.FastRagSourceScopeExtractor;
import com.svedentsov.qa.shared.task.TaskLifecycleService;
import com.svedentsov.qa.shared.task.TaskStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.context.ContextView;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Описывает вложенный компонент Agent Workflow Intent Handler, используемый в контуре универсального агентского workflow.
 */
@Slf4j
@Service
public class AgentWorkflowUseCase implements AssistantIntentHandler {

    public static final String ROUTE_TRACE_CONTEXT_KEY = AgentWorkflowTraceSupport.ROUTE_TRACE_CONTEXT_KEY;

    private static final String AGENT_WORKFLOW_DISABLED_MESSAGE = "Агентский режим отключен конфигурацией.";
    private static final String WORKFLOW_STATUS_PREPARING = "Подготавливаю контекст агентского сценария...";
    private static final String WORKFLOW_STATUS_RUNNING = "Планирую и выполняю агентский сценарий...";
    private static final String WORKFLOW_STATUS_SAVING = "Сохраняю результат агентского сценария...";
    private static final String MISSING_TASK_ID_MESSAGE = "Agent runtime requires a durable taskId.";
    private static final String WORKFLOW_THINKING_STEP = "Агентский сценарий";
    private static final int AGENT_ANSWER_STREAM_CHUNK_CHARS = 80;
    private static final Duration AGENT_ANSWER_STREAM_CHUNK_DELAY = Duration.ofMillis(35);

    private final AgentPipelineExecutionService orchestratorService;
    private final ConversationSessionService conversationSessionService;
    private final TurnAcceptanceService turnAcceptanceService;
    private final TurnWriter turnWriter;
    private final AgentTurnContextBuilder turnContextBuilder;
    private final AgentRuntimeService runtimeService;
    private final AgentWorkflowProperties workflowProperties;
    private final OrchestrationTimeSource timeSource;
    private final OrchestrationIdSource idSource;
    private final TaskLifecycleService taskLifecycleService;
    private final TurnTerminalStateCoordinator terminalStateCoordinator;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final RagProvenanceFollowUpService provenanceFollowUpService;
    private final RagApplicationService ragApplicationService;
    private final DirectRagEvidenceCommitService directRagEvidenceCommitService;
    private final MultilingualDeterministicCommandParser deterministicCommandParser;
    @Nullable
    private final AgentRuntimeTranscriptService transcriptService;
    private final AgentWorkflowTraceSupport traceSupport;
    private final AgentWorkflowKnowledgeSourcesBuilder knowledgeSourcesBuilder;
    private final AgentWorkflowResponseComposer responseComposer;
    private final AtomicBoolean rolloutWarningLogged = new AtomicBoolean();
    private final Set<UUID> terminalErrorTaskIds = ConcurrentHashMap.newKeySet();

    @Autowired
    public AgentWorkflowUseCase(
        AgentPipelineExecutionService orchestratorService,
        ConversationSessionService conversationSessionService,
        TurnAcceptanceService turnAcceptanceService,
        TurnWriter turnWriter,
        AgentTurnContextBuilder turnContextBuilder,
        AgentRuntimeService runtimeService,
        AgentWorkflowProperties workflowProperties,
        OrchestrationTimeSource timeSource,
        OrchestrationIdSource idSource,
        TaskLifecycleService taskLifecycleService,
        OrchestrationBackgroundProcessSupervisor backgroundSupervisor,
        RagProvenanceFollowUpService provenanceFollowUpService,
        RagApplicationService ragApplicationService,
        DirectRagEvidenceCommitService directRagEvidenceCommitService,
        MultilingualDeterministicCommandParser deterministicCommandParser,
        @Nullable AgentRuntimeTranscriptService transcriptService
    ) {
        this.orchestratorService = orchestratorService;
        this.conversationSessionService = conversationSessionService;
        this.turnAcceptanceService = turnAcceptanceService;
        this.turnWriter = turnWriter;
        this.turnContextBuilder = turnContextBuilder;
        this.runtimeService = runtimeService;
        this.workflowProperties = workflowProperties == null ? new AgentWorkflowProperties() : workflowProperties;
        this.timeSource = Objects.requireNonNull(timeSource, "timeSource");
        this.idSource = Objects.requireNonNull(idSource, "idSource");
        this.taskLifecycleService = taskLifecycleService;
        this.terminalStateCoordinator = new TurnTerminalStateCoordinator(taskLifecycleService);
        this.backgroundSupervisor = Objects.requireNonNull(
            backgroundSupervisor,
            "backgroundSupervisor"
        );
        this.provenanceFollowUpService = Objects.requireNonNull(
            provenanceFollowUpService,
            "provenanceFollowUpService"
        );
        this.ragApplicationService = Objects.requireNonNull(
            ragApplicationService,
            "ragApplicationService"
        );
        this.directRagEvidenceCommitService = Objects.requireNonNull(
            directRagEvidenceCommitService,
            "directRagEvidenceCommitService"
        );
        this.deterministicCommandParser = Objects.requireNonNull(
            deterministicCommandParser,
            "deterministicCommandParser"
        );
        this.transcriptService = transcriptService;
        this.traceSupport = new AgentWorkflowTraceSupport(this.workflowProperties, taskLifecycleService);
        this.knowledgeSourcesBuilder = new AgentWorkflowKnowledgeSourcesBuilder();
        this.responseComposer = new AgentWorkflowResponseComposer();
    }

    @Override
    public QueryIntent intent() {
        return QueryIntent.AGENT_WORKFLOW;
    }

    @Override
    public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
        return handleSync(UniversalAssistantContractMapper.toUniversalRequest(request), taskId).then();
    }

    @Override
    public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
        return handleStream(UniversalAssistantContractMapper.toUniversalRequest(request), taskId)
            .map(UniversalAssistantContractMapper::toStreamEvent);
    }

    Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        if (!workflowProperties.isEnabled()) {
            return Mono.just(disabledSyncResponse(request));
        }
        if (taskId == null) {
            return Mono.error(new IllegalArgumentException(MISSING_TASK_ID_MESSAGE));
        }
        logRolloutWarning(request, taskId);
        AtomicReference<AcceptedUserTurn> acceptedTurnRef = new AtomicReference<>();
        AtomicReference<AgentRuntimeCorrelationIds> correlationRef = new AtomicReference<>();
        return conversationSessionService.findOrCreateSession(request.sessionId())
            .flatMap(session -> turnAcceptanceService.accept(acceptCommand(session.getSessionId(), request))
                .flatMap(acceptedTurn -> {
                    acceptedTurnRef.set(acceptedTurn);
                    UniversalRequest effectiveRequest = acceptedTurn.effectiveRequest(request);
                    AgentRuntimeCorrelationIds correlationIds = newRuntimeCorrelation(acceptedTurn, taskId);
                    correlationRef.set(correlationIds);
                    return provenanceFollowUpService.answer(acceptedTurn)
                        .flatMap(answer -> persistProvenanceSync(acceptedTurn, taskId, answer))
                        .switchIfEmpty(Mono.defer(() -> requiresGroundedRagHandoff(acceptedTurn)
                            ? ragApplicationService.processAcceptedTurnAsync(
                                    acceptedTurn,
                                    UniversalAssistantContractMapper.toAssistantTurnRequest(effectiveRequest),
                                    taskId
                                )
                                .map(this::groundedRagSyncResponse)
                            : continueRuntimeSync(
                                acceptedTurn,
                                effectiveRequest,
                                taskId,
                                correlationIds
                            )))
                        .onErrorResume(
                            error -> persistWorkflowSyncError(
                                effectiveRequest,
                                taskId,
                                error,
                                acceptedTurn,
                                correlationIds
                            ));
                }))
            .doOnCancel(() -> cancelWorkflow(
                request,
                taskId,
                null,
                acceptedTurnRef.get(),
                correlationRef.get()
            ));
    }

    Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        if (!workflowProperties.isEnabled()) {
            return Flux.just(OrchestrationErrorFactory.of(
                com.svedentsov.qa.assistant.contract.AssistantErrorCode.POLICY_DENIED,
                AGENT_WORKFLOW_DISABLED_MESSAGE
            ));
        }
        if (taskId == null) {
            return Flux.error(new IllegalArgumentException(MISSING_TASK_ID_MESSAGE));
        }
        logRolloutWarning(request, taskId);
        return Flux.deferContextual(contextView -> {
            List<Map<String, Object>> routeTrace = traceSupport.routeTrace(contextView);
            AtomicReference<AcceptedUserTurn> acceptedTurnRef = new AtomicReference<>();
            AtomicReference<AgentRuntimeCorrelationIds> correlationRef = new AtomicReference<>();
            AtomicBoolean terminalResponseEmitted = new AtomicBoolean(false);
            return conversationSessionService.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> turnAcceptanceService.accept(acceptCommand(session.getSessionId(), request))
                    .flatMapMany(acceptedTurn -> {
                        acceptedTurnRef.set(acceptedTurn);
                        UniversalRequest effectiveRequest = acceptedTurn.effectiveRequest(request);
                        AgentRuntimeCorrelationIds correlationIds = newRuntimeCorrelation(
                            acceptedTurn,
                            taskId
                        );
                        correlationRef.set(correlationIds);
                        return provenanceFollowUpService.answer(acceptedTurn)
                            .flatMapMany(answer -> persistProvenanceStream(
                                acceptedTurn,
                                taskId,
                                answer
                            ))
                            .switchIfEmpty(Flux.defer(() -> requiresGroundedRagHandoff(acceptedTurn)
                                ? ragApplicationService.processAcceptedTurnStream(
                                        acceptedTurn,
                                        UniversalAssistantContractMapper.toAssistantTurnRequest(effectiveRequest),
                                        taskId
                                    )
                                    .map(UniversalAssistantContractMapper::toUniversalResponse)
                                : continueRuntimeStream(
                                    acceptedTurn,
                                    effectiveRequest,
                                    taskId,
                                    correlationIds,
                                    routeTrace
                                )));
                    }))
                .onErrorResume(error -> {
                    if (taskId != null) {
                        terminalErrorTaskIds.add(taskId);
                    }
                    if (error instanceof SourceResolutionException sourceError) {
                        log.warn(
                            "Explicit source resolution failed: internalCode={}, sourceId={}, retryable={}",
                            sourceError.internalCode(),
                            sourceError.sourceId(),
                            sourceError.retryable()
                        );
                    } else if (error instanceof AgentRuntimeRecoverableException) {
                        log.warn(
                            "Среда выполнения агента остановилась на восстанавливаемой контрольной точке: taskId={}, runId={}, reason={}",
                            taskId,
                            runtimeRunId(correlationRef.get()),
                            AgentRuntimeLogSanitizer.errorSummary(error)
                        );
                    } else {
                        log.error(
                            "Агентский сценарий завершился ошибкой: taskId={}, runId={}, failure={}",
                            taskId,
                            runtimeRunId(correlationRef.get()),
                            AgentRuntimeLogSanitizer.errorSummary(error)
                        );
                    }
                    return persistWorkflowError(
                        request, taskId, error, routeTrace, acceptedTurnRef.get(), correlationRef.get()
                    );
                })
                // A transport client may close its stream immediately after it receives the
                // final Done event. That is not a user cancellation: the durable turn has
                // already been committed and a second cancellation write would conflict with
                // its terminal journal entry.
                .doOnNext(response -> {
                    if (response instanceof UniversalResponse.Done) {
                        terminalResponseEmitted.set(true);
                    }
                })
                .doOnCancel(() -> {
                    if (!terminalResponseEmitted.get()) {
                        cancelWorkflow(
                            request, taskId, contextView, acceptedTurnRef.get(), correlationRef.get()
                        );
                    }
                });
        });
    }

    private Mono<UniversalSyncResponse> continueRuntimeSync(
        AcceptedUserTurn acceptedTurn,
        UniversalRequest effectiveRequest,
        UUID taskId,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        SourceResolutionException readinessFailure = acceptedTurn
            .sourceContext()
            .runtimeReadinessFailure();
        if (readinessFailure != null) {
            return persistWorkflowSyncError(
                effectiveRequest,
                taskId,
                readinessFailure,
                acceptedTurn,
                correlationIds
            );
        }
        AgentRuntimeDeadline deadline = workflowDeadline();
        return deadline.enforce(
                turnContextBuilder.build(effectiveRequest),
                "runtime-context-build",
                timeSource
            )
            .map(context -> deadline.attach(withRuntimeCorrelation(
                context,
                correlationIds,
                acceptedTurn.sourceContext()
            )))
            .flatMap(context -> runRuntimeSync(
                acceptedTurn,
                effectiveRequest,
                context,
                taskId
            ));
    }

    private boolean requiresGroundedRagHandoff(AcceptedUserTurn acceptedTurn) {
        if (UnsupportedKnowledgeMutationPolicy.requiresRuntimeDecision(acceptedTurn.userContent())) {
            return false;
        }
        if (deterministicCommandParser.parse(acceptedTurn.userContent()).isPresent()) {
            return false;
        }
        if (FastRagFileInventoryIntent.matches(acceptedTurn.userContent())) {
            return true;
        }
        if (!FastRagSourceScopeExtractor.sourceNames(acceptedTurn.userContent()).isEmpty()) {
            return true;
        }
        AcceptedTurnSourceContext sourceContext = acceptedTurn.sourceContext();
        return sourceContext.registryApplied()
            && sourceContext.groundingRequired()
            && sourceContext.runtimeReadinessFailure() == null;
    }

    private UniversalSyncResponse groundedRagSyncResponse(RagQueryResponse response) {
        return new UniversalSyncResponse(
            response.answer(),
            null,
            null,
            response.sourceCitations(),
            response.queryFormationHistory(),
            response.finalPrompt(),
            response.sessionId(),
            QueryIntent.AGENT_WORKFLOW,
            null,
            response.totalTokens(),
            response.durationMs(),
            response.modelName(),
            AgentRuntimeStatus.COMPLETED
        );
    }

    private Flux<UniversalResponse> continueRuntimeStream(
        AcceptedUserTurn acceptedTurn,
        UniversalRequest effectiveRequest,
        UUID taskId,
        AgentRuntimeCorrelationIds correlationIds,
        List<Map<String, Object>> routeTrace
    ) {
        SourceResolutionException readinessFailure = acceptedTurn
            .sourceContext()
            .runtimeReadinessFailure();
        if (readinessFailure != null) {
            terminalErrorTaskIds.add(taskId);
            return persistWorkflowError(
                effectiveRequest,
                taskId,
                readinessFailure,
                routeTrace,
                acceptedTurn,
                correlationIds
            );
        }
        AgentRuntimeDeadline deadline = workflowDeadline();
        return Flux.concat(
            Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_PREPARING)),
            deadline.enforce(
                    turnContextBuilder.build(effectiveRequest),
                    "runtime-context-build",
                    timeSource
                )
                .map(context -> deadline.attach(withRuntimeCorrelation(
                    context,
                    correlationIds,
                    acceptedTurn.sourceContext()
                )))
                .flatMapMany(context -> {
                    UniversalResponse.Sources sources = knowledgeSourcesBuilder.fromContext(context);
                    return Flux.concat(
                        Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_RUNNING)),
                        runRuntimeStream(
                            acceptedTurn,
                            effectiveRequest,
                            context,
                            taskId,
                            sources,
                            routeTrace
                        )
                    );
                })
        );
    }

    private Mono<UniversalSyncResponse> persistProvenanceSync(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        RagAnswer answer
    ) {
        UniversalResponse.Sources contextSources = provenanceSources(answer);
        return saveProvenanceTurn(acceptedTurn, taskId, answer)
            .flatMap(saved -> markTaskForRuntimeStatus(
                    taskId,
                    AgentRuntimeStatus.COMPLETED,
                    List.of()
                )
                .thenReturn(syncResponse(
                    answer.answer(),
                    acceptedTurn.sessionId(),
                    durableSources(saved, contextSources),
                    AgentRuntimeStatus.COMPLETED
                )));
    }

    private Flux<UniversalResponse> persistProvenanceStream(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        RagAnswer answer
    ) {
        UniversalResponse.Sources contextSources = provenanceSources(answer);
        Flux<UniversalResponse> saveAndRespond = saveProvenanceTurn(acceptedTurn, taskId, answer)
            .flatMapMany(saved -> markTaskForRuntimeStatus(
                    taskId,
                    AgentRuntimeStatus.COMPLETED,
                    List.of()
                )
                .thenMany(Flux.concat(
                    durableSourceEvents(saved, contextSources),
                    streamAnswerThenDone(
                        answer.answer(),
                        "Ответ о происхождении источников сохранен.",
                        AgentRuntimeStatus.COMPLETED
                    )
                )));
        return Flux.concat(
            Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_SAVING)),
            saveAndRespond
        );
    }

    private Mono<TurnWriteResult> saveProvenanceTurn(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        RagAnswer answer
    ) {
        List<SourceCitation> citations = List.copyOf(
            answer.sourceCitations() == null ? List.of() : answer.sourceCitations()
        );
        AssistantPayload assistant = new AssistantPayload(
            answer.answer(),
            answer.finalPrompt(),
            new ModelUsage(
                answer.modelName(),
                null,
                null,
                answer.totalTokens(),
                answer.durationMs()
            ),
            List.of()
        );
        if (citations.isEmpty()) {
            return turnWriter.save(SaveTurnCommand.conversation(
                acceptedTurn,
                taskId,
                assistant,
                List.of(),
                TurnOutcome.SUCCEEDED
            ));
        }
        if (!DirectRagEvidenceCommitService.supportsFollowUp(acceptedTurn, citations)) {
            return Mono.error(new IllegalStateException(
                "Provenance follow-up citations are not eligible for an evidence commit"
            ));
        }
        return directRagEvidenceCommitService.prepareFollowUp(acceptedTurn, taskId, citations)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Eligible provenance follow-up did not produce an evidence manifest"
            )))
            .flatMap(prepared -> turnWriter.save(SaveTurnCommand.runtime(
                acceptedTurn,
                taskId,
                assistant,
                prepared.correlation(),
                prepared.evidenceIds(),
                AgentRuntimeStatus.COMPLETED,
                false
            )));
    }

    private UniversalResponse.Sources provenanceSources(RagAnswer answer) {
        return new UniversalResponse.Sources(
            answer.sourceCitations(),
            answer.queryFormationHistory(),
            answer.finalPrompt()
        );
    }

    private Mono<UniversalSyncResponse> runRuntimeSync(
        AcceptedUserTurn acceptedTurn,
        UniversalRequest request,
        AgentContext context,
        UUID taskId
    ) {
        return runtimeService.run(request, context, taskId)
            .flatMap(result -> enforcePersistenceDeadline(
                context,
                result,
                persistRuntimeSync(acceptedTurn, request, context, taskId, result),
                "assistant-persistence"
            ));
    }

    private Mono<UniversalSyncResponse> persistRuntimeSync(
        AcceptedUserTurn acceptedTurn,
        UniversalRequest request,
        AgentContext context,
        UUID taskId,
        AgentRuntimeResult result
    ) {
        String answer = result.finalAnswer();
        UniversalResponse.Sources sources = knowledgeSourcesBuilder.fromContext(context);
        String finalPrompt = sources != null ? sources.finalPrompt() : null;
        List<Map<String, Object>> runtimeTrace = traceSupport.runtimeTracePayload(
            result,
            AgentRuntimeCorrelationIds.from(context)
        );
        AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.from(context);
        ModelUsage modelUsage = AgentRuntimeModelUsageResolver.resolve(request, result);
        return saveRuntimeTurn(
                acceptedTurn,
                answer,
                taskId,
                finalPrompt,
                runtimeTrace,
                result.status(),
                correlationIds,
                result.usedEvidenceIds(),
                modelUsage
            )
            .flatMap(saved -> markTaskForRuntimeResult(taskId, result)
                .thenReturn(syncResponse(
                    answer,
                    acceptedTurn.sessionId(),
                    durableSources(saved, sources),
                    result.status()
                )));
    }

    private Flux<UniversalResponse> runRuntimeStream(
        AcceptedUserTurn acceptedTurn,
        UniversalRequest request,
        AgentContext context,
        UUID taskId,
        UniversalResponse.Sources contextSources,
        List<Map<String, Object>> routeTrace
    ) {
        return runtimeService.run(request, context, taskId)
            .flatMapMany(result -> {
                AgentRuntimeCorrelationIds correlationIds = AgentRuntimeCorrelationIds.from(context);
                List<Map<String, Object>> runtimeTrace = traceSupport.mergeTrace(
                    routeTrace,
                    traceSupport.runtimeTracePayload(result, correlationIds)
                );
                return enforcePersistenceDeadline(
                    context,
                    result,
                    persistRuntimeStream(
                        acceptedTurn,
                        request,
                        taskId,
                        contextSources,
                        result,
                        runtimeTrace,
                        correlationIds
                    ),
                    "assistant-persistence"
                );
            });
    }

    private Flux<UniversalResponse> persistRuntimeStream(
        AcceptedUserTurn acceptedTurn,
        UniversalRequest request,
        UUID taskId,
        UniversalResponse.Sources contextSources,
        AgentRuntimeResult result,
        List<Map<String, Object>> runtimeTrace,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        String answer = result.finalAnswer();
        String finalPrompt = contextSources == null ? null : contextSources.finalPrompt();
        List<Map<String, Object>> persistedRuntimeTrace = traceSupport.withCorrelationPreservingInternalCallPairs(
            runtimeTrace,
            correlationIds
        );
        ModelUsage modelUsage = AgentRuntimeModelUsageResolver.resolve(request, result);
        Flux<UniversalResponse> saveAndRespond = saveRuntimeTurn(
                acceptedTurn,
                answer,
                taskId,
                finalPrompt,
                persistedRuntimeTrace,
                result.status(),
                correlationIds,
                result.usedEvidenceIds(),
                modelUsage
            )
            .flatMapMany(saved -> markTaskForRuntimeStatus(
                    taskId,
                    result.status(),
                    result.trace()
                )
                .thenMany(Flux.concat(
                        traceSupport.workflowTraceEvents(persistedRuntimeTrace),
                        durableSourceEvents(saved, contextSources),
                        streamAnswerThenDone(answer, runtimeDoneMessage(result.status()), result.status())
                    )));
        return Flux.concat(
            Flux.just(new UniversalResponse.StatusUpdate(WORKFLOW_STATUS_SAVING)),
            saveAndRespond
        );
    }

    private Flux<UniversalResponse> streamAnswerThenDone(String answer, String doneMessage) {
        return streamAnswerThenDone(answer, doneMessage, null, AGENT_ANSWER_STREAM_CHUNK_DELAY);
    }

    private Flux<UniversalResponse> streamAnswerThenDone(
        String answer,
        String doneMessage,
        AgentRuntimeStatus runtimeStatus
    ) {
        return streamAnswerThenDone(answer, doneMessage, runtimeStatus, AGENT_ANSWER_STREAM_CHUNK_DELAY);
    }

    private Flux<UniversalResponse> streamAnswerThenDone(String answer, String doneMessage, Duration chunkDelay) {
        return streamAnswerThenDone(answer, doneMessage, null, chunkDelay);
    }

    private Flux<UniversalResponse> streamAnswerThenDone(
        String answer,
        String doneMessage,
        AgentRuntimeStatus runtimeStatus,
        Duration chunkDelay
    ) {
        return Flux.concat(
            Flux.just(new UniversalResponse.ThinkingThought(
                WORKFLOW_THINKING_STEP,
                UniversalResponse.ThoughtStatus.RUNNING
            )),
            streamAnswerContent(answer, chunkDelay),
            Flux.just(
                new UniversalResponse.ThinkingThought(
                    WORKFLOW_THINKING_STEP,
                    UniversalResponse.ThoughtStatus.COMPLETED
                ),
                new UniversalResponse.Done(doneMessage, runtimeStatus)
            )
        );
    }

    private Flux<UniversalResponse> streamAnswerContent(String answer) {
        return streamAnswerContent(answer, AGENT_ANSWER_STREAM_CHUNK_DELAY);
    }

    private Flux<UniversalResponse> streamAnswerContent(String answer, Duration chunkDelay) {
        if (answer == null || answer.isEmpty()) {
            return Flux.empty();
        }
        List<UniversalResponse> chunks = new ArrayList<>();
        for (int start = 0; start < answer.length(); start += AGENT_ANSWER_STREAM_CHUNK_CHARS) {
            int end = Math.min(answer.length(), start + AGENT_ANSWER_STREAM_CHUNK_CHARS);
            chunks.add(new UniversalResponse.Content(answer.substring(start, end)));
        }
        Flux<UniversalResponse> contentStream = Flux.fromIterable(chunks);
        if (chunks.size() <= 1) {
            return contentStream;
        }
        return contentStream.delayElements(chunkDelay);
    }

    private Duration workflowTimeout() {
        return Duration.ofSeconds(Math.max(1, workflowProperties.getRuntimeMaxDurationSeconds()));
    }

    private Flux<UniversalResponse> persistWorkflowError(
        UniversalRequest request,
        UUID taskId,
        Throwable error,
        List<Map<String, Object>> prefixTrace,
        AcceptedUserTurn acceptedTurn,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        boolean recoverable = isRecoverable(error);
        AgentRuntimeStatus runtimeStatus = failureStatus(error, recoverable);
        String message = responseComposer.userFacingFailureMessage(error, runtimeStatus);
        List<Map<String, Object>> baseTrace = traceSupport.mergeTrace(
            traceSupport.mergeTrace(prefixTrace, traceSupport.runtimeExceptionTrace(error)),
            traceSupport.workflowErrorTrace(runtimeStatus, message)
        );
        List<Map<String, Object>> workflowTrace = traceSupport.ensureRuntimeStatusTrace(
            baseTrace,
            runtimeStatus,
            message,
            correlationIds
        );
        Mono<Void> persistence = acceptedTurn != null
            ? saveRuntimeTurn(
                acceptedTurn,
                message,
                taskId,
                null,
                workflowTrace,
                runtimeStatus,
                correlationOrTerminal(acceptedTurn, taskId, correlationIds),
                List.of()
            ).then()
            : Mono.empty();
        return persistence
            .thenMany(Flux.concat(
                traceSupport.workflowTraceEvents(workflowTrace),
                Flux.<UniversalResponse>just(
                    OrchestrationErrorFactory.fromSafeMessage(error, message),
                    new UniversalResponse.Done("Агентский сценарий завершился ошибкой.", runtimeStatus)
                )
            ))
            .timeout(terminalPersistenceGrace())
            .onErrorResume(saveError -> {
                log.warn("Не удалось сохранить сообщение об ошибке агентского сценария: {}",
                    AgentRuntimeLogSanitizer.errorSummary(saveError), saveError);
                return Flux.just(OrchestrationErrorFactory.fromSafeMessage(error, message));
            });
    }

    private Mono<UniversalSyncResponse> persistWorkflowSyncError(
        UniversalRequest request,
        UUID taskId,
        Throwable error,
        AcceptedUserTurn acceptedTurn,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        AgentRuntimeStatus runtimeStatus = failureStatus(error, isRecoverable(error));
        String message = responseComposer.userFacingFailureMessage(error, runtimeStatus);
        List<Map<String, Object>> baseTrace = traceSupport.mergeTrace(
            traceSupport.runtimeExceptionTrace(error),
            traceSupport.workflowErrorTrace(runtimeStatus, message)
        );
        List<Map<String, Object>> workflowTrace = traceSupport.ensureRuntimeStatusTrace(
            baseTrace,
            runtimeStatus,
            message,
            correlationIds
        );
        if (error instanceof SourceResolutionException sourceError) {
            log.warn(
                "Explicit source resolution failed during sync run: internalCode={}, sourceId={}, retryable={}",
                sourceError.internalCode(),
                sourceError.sourceId(),
                sourceError.retryable()
            );
        } else {
            log.error(
                "Agent runtime sync run failed: taskId={}, runId={}, failure={}",
                taskId,
                runtimeRunId(correlationIds),
                AgentRuntimeLogSanitizer.errorSummary(error)
            );
        }
        return saveRuntimeTurn(
                acceptedTurn,
                message,
                taskId,
                null,
                workflowTrace,
                runtimeStatus,
                correlationOrTerminal(acceptedTurn, taskId, correlationIds),
                List.of()
            )
            .then(markTaskFailed(taskId, error))
            .thenReturn(syncResponse(message, acceptedTurn.sessionId(), null, runtimeStatus))
            .timeout(terminalPersistenceGrace())
            .onErrorResume(saveError -> {
                log.warn(
                    "Agent runtime sync failure persistence exceeded cleanup grace: errorType={}",
                    saveError.getClass().getSimpleName()
                );
                return Mono.just(syncResponse(message, acceptedTurn.sessionId(), null, runtimeStatus));
            });
    }

    private boolean isRecoverable(Throwable error) {
        return error instanceof AgentRuntimeRecoverableException
            || error instanceof SourceResolutionException sourceError && sourceError.retryable();
    }

    private AgentRuntimeStatus failureStatus(Throwable error, boolean recoverable) {
        if (error instanceof AgentRuntimeDeadlineExceededException) {
            return AgentRuntimeStatus.TIMEOUT;
        }
        return recoverable ? AgentRuntimeStatus.INCOMPLETE : AgentRuntimeStatus.FAILED;
    }

    private AgentRuntimeDeadline workflowDeadline() {
        return AgentRuntimeDeadline.resolve(
            null,
            Math.max(1, workflowProperties.getRuntimeMaxDurationSeconds()),
            timeSource.now()
        );
    }

    private <T> Mono<T> enforcePersistenceDeadline(
        AgentContext context,
        AgentRuntimeResult result,
        Mono<T> persistence,
        String stage
    ) {
        return AgentRuntimeDeadline.from(context)
            .map(deadline -> result != null && result.status() == AgentRuntimeStatus.TIMEOUT
                ? persistence.timeout(
                terminalPersistenceGrace(),
                Mono.error(deadline.exceeded(stage + "-cleanup"))
            )
                : deadline.enforce(persistence, stage, timeSource))
            .orElse(persistence);
    }

    private <T> Flux<T> enforcePersistenceDeadline(
        AgentContext context,
        AgentRuntimeResult result,
        Flux<T> persistence,
        String stage
    ) {
        return AgentRuntimeDeadline.from(context)
            .map(deadline -> result != null && result.status() == AgentRuntimeStatus.TIMEOUT
                ? persistence.timeout(
                terminalPersistenceGrace(),
                Mono.error(deadline.exceeded(stage + "-cleanup"))
            )
                : deadline.enforce(persistence, stage, timeSource))
            .orElse(persistence);
    }

    private Duration terminalPersistenceGrace() {
        return Duration.ofMillis(Math.min(
            30_000L,
            Math.max(1, workflowProperties.getRuntimeTerminalPersistenceGraceMillis())
        ));
    }

    private UUID runtimeRunId(AgentRuntimeCorrelationIds correlationIds) {
        return correlationIds == null ? null : correlationIds.runId();
    }

    private AcceptTurnCommand acceptCommand(UUID sessionId, UniversalRequest request) {
        return new AcceptTurnCommand(
            sessionId,
            request.clientTurnId(),
            request.parentMessageId(),
            request.query(),
            request.fileIds(),
            request.knowledgePageIds(),
            UniversalAssistantContractMapper.toAssistantPromptUsages(request.promptUsages()),
            UniversalAssistantContractMapper.toAssistantInteractionMode(request.mode())
        );
    }

    private Mono<TurnWriteResult> saveRuntimeTurn(
        AcceptedUserTurn acceptedTurn,
        String assistantContent,
        UUID taskId,
        String finalPrompt,
        List<Map<String, Object>> workflowTrace,
        AgentRuntimeStatus runtimeStatus,
        AgentRuntimeCorrelationIds correlationIds,
        List<UUID> evidenceIds
    ) {
        return saveRuntimeTurn(
            acceptedTurn,
            assistantContent,
            taskId,
            finalPrompt,
            workflowTrace,
            runtimeStatus,
            correlationIds,
            evidenceIds,
            ModelUsage.empty()
        );
    }

    private Mono<TurnWriteResult> saveRuntimeTurn(
        AcceptedUserTurn acceptedTurn,
        String assistantContent,
        UUID taskId,
        String finalPrompt,
        List<Map<String, Object>> workflowTrace,
        AgentRuntimeStatus runtimeStatus,
        AgentRuntimeCorrelationIds correlationIds,
        List<UUID> evidenceIds,
        ModelUsage modelUsage
    ) {
        AssistantPayload assistant = new AssistantPayload(
            assistantContent,
            finalPrompt,
            modelUsage == null ? ModelUsage.empty() : modelUsage,
            workflowTrace
        );
        return turnWriter.save(SaveTurnCommand.runtime(
            acceptedTurn,
            taskId,
            assistant,
            correlationIds,
            evidenceIds,
            runtimeStatus,
            nativeTranscriptEnabled()
        ));
    }

    /**
     * A native runtime run may be written to the canonical journal only after the matching
     * transcript exists. Evidence-backed runtime persistence remains authoritative when that
     * optional transcript is disabled; only the journal's native-run correlation is omitted.
     */
    private boolean nativeTranscriptEnabled() {
        return transcriptService != null && transcriptService.enabled();
    }

    private AgentRuntimeCorrelationIds correlationOrTerminal(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        return correlationIds == null
            ? terminalPersistenceCorrelation(acceptedTurn, taskId)
            : correlationIds;
    }

    private AgentRuntimeCorrelationIds terminalPersistenceCorrelation(
        AcceptedUserTurn acceptedTurn,
        UUID taskId
    ) {
        Objects.requireNonNull(taskId, "taskId");
        int salt = 0;
        UUID runId;
        do {
            String seed = "agent-runtime-terminal-v1|" + acceptedTurn.sessionId()
                + "|" + acceptedTurn.branchId() + "|" + acceptedTurn.turnId()
                + "|" + taskId + "|" + salt++;
            runId = UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8));
        } while (runId.equals(acceptedTurn.sessionId())
            || runId.equals(acceptedTurn.branchId())
            || runId.equals(acceptedTurn.turnId())
            || runId.equals(taskId));
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
            new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                new AgentRuntimeCorrelationIds.SessionId(acceptedTurn.sessionId()),
                new AgentRuntimeCorrelationIds.BranchId(acceptedTurn.branchId()),
                new AgentRuntimeCorrelationIds.TurnId(acceptedTurn.turnId())
            ),
            new AgentRuntimeCorrelationIds.TaskId(taskId),
            new AgentRuntimeCorrelationIds.RunId(runId),
            null,
            null
        );
    }

    private void logRolloutWarning(UniversalRequest request, UUID taskId) {
        if (workflowProperties.isRolloutWarningsEnabled() && rolloutWarningLogged.compareAndSet(false, true)) {
            log.warn(
                "Агентский сценарий включен в режиме постепенного включения; сценарии только для чтения разрешены, а действия с внешними эффектами ограничены строгой предварительной проверкой. ID задачи={}, ID сессии={}, строгая предварительная проверка внешних эффектов={}",
                taskId,
                request.sessionId(),
                workflowProperties.isStrictSideEffectPreflight()
            );
        }
    }

    private AgentRuntimeCorrelationIds newRuntimeCorrelation(
        AcceptedUserTurn acceptedTurn,
        UUID taskId
    ) {
        return AgentRuntimeCorrelationIds.forAcceptedTurn(
            new AgentRuntimeCorrelationIds.AcceptedTurnCoordinates(
                new AgentRuntimeCorrelationIds.SessionId(acceptedTurn.sessionId()),
                new AgentRuntimeCorrelationIds.BranchId(acceptedTurn.branchId()),
                new AgentRuntimeCorrelationIds.TurnId(acceptedTurn.turnId())
            ),
            new AgentRuntimeCorrelationIds.TaskId(taskId),
            new AgentRuntimeCorrelationIds.RunId(idSource.next("agent-runtime-run")),
            null,
            null
        );
    }

    private AgentContext withRuntimeCorrelation(
        AgentContext context,
        AgentRuntimeCorrelationIds correlationIds,
        AcceptedTurnSourceContext sourceContext
    ) {
        Map<String, Object> payload = new LinkedHashMap<>(context.payload());
        payload.put("taskId", correlationIds.taskId());
        payload.put(AgentRuntimeCorrelationIds.CONTEXT_KEY, correlationIds);
        if (sourceContext != null && sourceContext.groundingRequired()) {
            payload.put(AcceptedTurnSourceContext.CONTEXT_GROUNDING_REQUIRED, true);
            payload.put(AcceptedTurnSourceContext.CONTEXT_BOUND_SOURCES, sourceContext.sourceHandles());
        }
        return new AgentContext(correlationIds.sessionId(), context.traceId(), payload);
    }

    private void cancelWorkflow(UUID taskId) {
        if (taskId != null) {
            backgroundSupervisor.launch(
                    "agent-workflow-cancel:" + taskId,
                    orchestratorService.cancelExecution(taskId)
            );
        }
    }

    private void cancelWorkflow(
        UniversalRequest request,
        UUID taskId,
        ContextView contextView,
        AcceptedUserTurn acceptedTurn,
        AgentRuntimeCorrelationIds correlationIds
    ) {
        if (request == null || taskId == null) {
            cancelWorkflow(taskId);
            return;
        }
        if (terminalErrorTaskIds.remove(taskId)) {
            return;
        }
        Mono<Void> cancellation = taskLifecycleService.getTaskStatus(taskId)
            .filter(status -> status == TaskStatus.RUNNING
                || status == TaskStatus.CANCELLATION_REQUESTED
                || status == TaskStatus.CANCELLED)
            .flatMap(status -> (status == TaskStatus.RUNNING
                    ? orchestratorService.cancelExecution(taskId)
                    : Mono.<Void>empty())
                .then(Mono.defer(() -> {
                    List<Map<String, Object>> taskTrace = traceSupport.taskLifecycleWorkflowTrace(taskId);
                    List<Map<String, Object>> baseTrace = traceSupport.mergeTrace(
                        traceSupport.mergeTrace(traceSupport.routeTrace(contextView), taskTrace),
                        traceSupport.workflowCancellationTrace(taskTrace)
                    );
                    String assistantContent = traceSupport.cancellationMessage(taskTrace);
                    List<Map<String, Object>> workflowTrace = traceSupport.ensureRuntimeStatusTrace(
                        baseTrace,
                        AgentRuntimeStatus.CANCELLED,
                        assistantContent,
                        correlationIds
                    );
                    Mono<Void> nativeTranscriptCancel = !nativeTranscriptEnabled() || correlationIds == null
                        ? Mono.empty()
                        : transcriptService.cancel(correlationIds, assistantContent);
                    if (acceptedTurn != null) {
                        return nativeTranscriptCancel.then(saveRuntimeTurn(
                            acceptedTurn,
                            assistantContent,
                            taskId,
                            null,
                            workflowTrace,
                            AgentRuntimeStatus.CANCELLED,
                            correlationOrTerminal(acceptedTurn, taskId, correlationIds),
                            List.of()
                        ).then());
                    }
                    return nativeTranscriptCancel;
                }))
                // Cancellation is a two-phase task transition. The transport/control path moves
                // the task to CANCELLATION_REQUESTED; the workflow owner acknowledges it only
                // after the canonical cancellation turn has been durably committed.
                .then(terminalStateCoordinator.terminalize(taskId, TurnOutcome.CANCELLED, null)))
            .then();
        backgroundSupervisor.launch(
                "agent-workflow-cancel-and-persist:" + taskId,
                cancellation,
                contextView
        );
    }

    private Mono<Void> markTaskForRuntimeResult(UUID taskId, AgentRuntimeResult result) {
        if (result == null) {
            return markTaskFailed(
                taskId,
                new AgentRuntimeRecoverableException("Agent runtime returned no result.", List.of())
            );
        }
        return markTaskForRuntimeStatus(taskId, result.status(), result.trace());
    }

    private Mono<Void> markTaskForRuntimeStatus(
        UUID taskId,
        AgentRuntimeStatus status,
        List<Map<String, Object>> trace
    ) {
        AgentRuntimeStatus effectiveStatus = status == null ? AgentRuntimeStatus.INCOMPLETE : status;
        TurnOutcome outcome = TurnOutcome.fromRuntimeStatus(effectiveStatus);
        Throwable failure = outcome.successful()
                || outcome == TurnOutcome.PENDING_APPROVAL
                || outcome == TurnOutcome.CONTROLLED_STOP
                || outcome == TurnOutcome.CANCELLED
                || outcome == TurnOutcome.TIMED_OUT
                ? null
                : new AgentRuntimeRecoverableException(
                        "Agent runtime finished with status " + effectiveStatus.name() + ".",
                        trace == null ? List.of() : trace
                );
        return terminalStateCoordinator.terminalize(taskId, outcome, failure);
    }

    private String runtimeDoneMessage(AgentRuntimeStatus status) {
        AgentRuntimeStatus effectiveStatus = status == null ? AgentRuntimeStatus.INCOMPLETE : status;
        return switch (effectiveStatus) {
            case COMPLETED -> "Цикл среды выполнения агента успешно завершен.";
            case PENDING_APPROVAL -> "Цикл агентского режима приостановлен и ожидает подтверждения.";
            case CONTROLLED_STOP -> "Цикл агентского режима остановлен контролируемо без успешного результата.";
            case PROVIDER_ERROR -> "Цикл агентского режима завершен из-за ошибки провайдера модели.";
            case BUDGET_EXHAUSTED -> "Цикл агентского режима остановлен после исчерпания бюджета.";
            case TIMEOUT -> "Цикл агентского режима завершен по тайм-ауту.";
            case CANCELLED -> "Цикл агентского режима отменен.";
            case INCOMPLETE -> "Цикл агентского режима завершен с неполным результатом.";
            case FAILED -> "Цикл агентского режима завершился ошибкой.";
        };
    }

    private Mono<Void> markTaskFailed(UUID taskId, Throwable error) {
        if (taskId == null) {
            return Mono.empty();
        }
        return terminalStateCoordinator.terminalize(taskId, TurnOutcome.FAILED, error);
    }

    private UniversalSyncResponse syncResponse(
        String answer,
        UUID sessionId,
        UniversalResponse.Sources sources,
        AgentRuntimeStatus runtimeStatus
    ) {
        return new UniversalSyncResponse(
            answer,
            null,
            null,
            sources != null ? sources.sources() : null,
            sources != null ? sources.queryFormationHistory() : null,
            sources != null ? sources.finalPrompt() : null,
            sessionId,
            intent(),
            null,
            null,
            null,
            null,
            runtimeStatus
        );
    }

    private UniversalResponse.Sources durableSources(
        TurnWriteResult saved,
        UniversalResponse.Sources contextSources
    ) {
        if (saved == null || saved.sourceCitations().isEmpty()) {
            return null;
        }
        return new UniversalResponse.Sources(
            saved.sourceCitations(),
            contextSources == null ? List.of() : contextSources.queryFormationHistory(),
            contextSources == null ? null : contextSources.finalPrompt()
        );
    }

    private Flux<UniversalResponse> durableSourceEvents(
        TurnWriteResult saved,
        UniversalResponse.Sources contextSources
    ) {
        UniversalResponse.Sources sources = durableSources(saved, contextSources);
        return sources == null ? Flux.empty() : Flux.just(sources);
    }

    private UniversalSyncResponse disabledSyncResponse(UniversalRequest request) {
        return new UniversalSyncResponse(
            AGENT_WORKFLOW_DISABLED_MESSAGE,
            null,
            null,
            null,
            null,
            null,
            request.sessionId(),
            intent(),
            null,
            null,
            null,
            null
        );
    }

}
