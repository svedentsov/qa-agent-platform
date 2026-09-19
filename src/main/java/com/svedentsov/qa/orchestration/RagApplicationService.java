package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.assistant.contract.AssistantErrorCode;
import com.svedentsov.qa.assistant.contract.AssistantError;
import com.svedentsov.qa.assistant.contract.AssistantQueryStep;
import com.svedentsov.qa.assistant.contract.AssistantSourceCitation;
import com.svedentsov.qa.assistant.contract.AssistantStreamEvent;
import com.svedentsov.qa.assistant.contract.AssistantTurnRequest;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.orchestration.conversation.AcceptTurnCommand;
import com.svedentsov.qa.orchestration.conversation.AcceptedUserTurn;
import com.svedentsov.qa.orchestration.conversation.AssistantPayload;
import com.svedentsov.qa.orchestration.conversation.AssistantFailureDetails;
import com.svedentsov.qa.orchestration.conversation.ConversationSessionService;
import com.svedentsov.qa.orchestration.conversation.ModelUsage;
import com.svedentsov.qa.orchestration.conversation.SaveTurnCommand;
import com.svedentsov.qa.orchestration.conversation.TurnAcceptanceService;
import com.svedentsov.qa.orchestration.conversation.TurnWriter;
import com.svedentsov.qa.orchestration.compatibility.UniversalAssistantContractMapper;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.handlers.AssistantIntentHandler;
import com.svedentsov.qa.orchestration.runtime.OrchestrationBackgroundProcessSupervisor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeStatus;
import com.svedentsov.qa.orchestration.runtime.TurnOutcome;
import com.svedentsov.qa.orchestration.runtime.evidence.DirectRagEvidenceCommitService;
import com.svedentsov.qa.orchestration.stream.AssistantFailureDiagnosticCapture;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
import com.svedentsov.qa.rag.fast.FastRagFileInventoryIntent;
import com.svedentsov.qa.rag.fast.RagRouteDecisionService;
import com.svedentsov.qa.rag.observability.RagFastRouteMetrics;
import com.svedentsov.qa.rag.pipeline.steps.RagPipelineOrchestrator;
import com.svedentsov.qa.shared.exception.ProcessingException;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

/** RAG application workflow with durable USER acceptance and one assistant write boundary. */
@Service
@Slf4j
@RequiredArgsConstructor
public class RagApplicationService implements AssistantIntentHandler {

    private static final String EXACT_CACHE_MODEL_NAME = "exact-cache";
    private static final String SEMANTIC_CACHE_MODEL_NAME = "semantic-cache";

    private final RagPipelineOrchestrator ragPipelineOrchestrator;
    private final ConversationSessionService conversationSessionService;
    private final TurnAcceptanceService turnAcceptanceService;
    private final TurnWriter turnWriter;
    private final ChatHistoryService chatHistoryService;
    private final SemanticCacheService semanticCacheService;
    private final RagResponseProcessor responseProcessor;
    private final FastRagAnswerService fastRagAnswerService;
    private final RagFastRouteMetrics routeMetrics;
    private final RagRouteDecisionService routeDecisionService;
    private final OrchestrationBackgroundProcessSupervisor backgroundSupervisor;
    private final DirectRagEvidenceCommitService directRagEvidenceCommitService;
    private final RagProvenanceFollowUpService provenanceFollowUpService;

    @Override
    public QueryIntent intent() {
        return QueryIntent.RAG_QUERY;
    }

    @Override
    public Mono<Void> execute(AssistantTurnRequest request, UUID taskId) {
        logRequestDetails(request, taskId);
        return processRagRequestAsync(request, taskId).then();
    }

    @Override
    public Flux<AssistantStreamEvent> streamTurn(AssistantTurnRequest request, UUID taskId) {
        logRequestDetails(request, taskId);
        return processRagRequestStream(request, taskId)
            .map(this::toAssistantEvent)
            .onErrorResume(this::handleStreamError);
    }

    /** Universal entry point preserves the stable client turn identifier. */
    public Mono<RagQueryResponse> processRagRequestAsync(UniversalRequest request, UUID taskId) {
        return processRagRequestAsync(UniversalAssistantContractMapper.toAssistantTurnRequest(request), taskId);
    }

    public Mono<RagQueryResponse> processRagRequestAsync(AssistantTurnRequest request, UUID taskId) {
        return prepare(request).flatMap(prepared -> processPreparedAsync(prepared, taskId)
            .onErrorResume(error -> persistAcceptedTurnError(
                prepared.acceptedTurn(), taskId, error
            ).then(Mono.<RagQueryResponse>error(error))));
    }

    /** Universal streaming entry point preserves the stable client turn identifier. */
    public Flux<StreamingResponsePart> processRagRequestStream(UniversalRequest request, UUID taskId) {
        return processRagRequestStream(UniversalAssistantContractMapper.toAssistantTurnRequest(request), taskId);
    }

    public Flux<StreamingResponsePart> processRagRequestStream(AssistantTurnRequest request, UUID taskId) {
        return prepare(request).flatMapMany(prepared -> processPreparedStream(prepared, taskId)
            .onErrorResume(error -> persistAcceptedTurnError(
                prepared.acceptedTurn(), taskId, error
            ).thenMany(Flux.<StreamingResponsePart>error(error))));
    }

    /**
     * Executes RAG for a USER turn that was already accepted by another intent handler.
     *
     * <p>Source inheritance is resolved transactionally during acceptance, which is later than
     * the transport-level intent decision. Agent mode therefore hands a canonically grounded
     * turn to this method instead of accepting the same USER message a second time.</p>
     */
    Mono<RagQueryResponse> processAcceptedTurnAsync(
        AcceptedUserTurn acceptedTurn,
        AssistantTurnRequest effectiveRequest,
        UUID taskId
    ) {
        return prepareAccepted(acceptedTurn, effectiveRequest)
            .flatMap(prepared -> processPreparedAsync(prepared, taskId));
    }

    /** Streaming counterpart of {@link #processAcceptedTurnAsync}. */
    Flux<AssistantStreamEvent> processAcceptedTurnStream(
        AcceptedUserTurn acceptedTurn,
        AssistantTurnRequest effectiveRequest,
        UUID taskId
    ) {
        return prepareAccepted(acceptedTurn, effectiveRequest)
            .flatMapMany(prepared -> processPreparedStream(prepared, taskId))
            .map(this::toAssistantEvent);
    }

    /**
     * An accepted USER turn must never be left without its canonical assistant terminal.
     * Wire errors and task status are separate projections and cannot close the conversation
     * journal on their own.
     */
    private Mono<Void> persistAcceptedTurnError(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        Throwable error
    ) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        if (cause instanceof CancellationException || cause instanceof IOException) {
            return Mono.empty();
        }
        AssistantStreamEvent.Error publicError = OrchestrationErrorFactory.assistantFrom(error);
        TurnOutcome outcome = publicError.code() == AssistantErrorCode.POLICY_DENIED
            ? TurnOutcome.BLOCKED
            : TurnOutcome.FAILED;
        AssistantFailureDetails failureDetails = new AssistantFailureDetails(
            new AssistantError(
                publicError.code(),
                publicError.message(),
                publicError.diagnosticReference()
            ),
            AssistantFailureDiagnosticCapture.captured(
                error,
                acceptedTurn.interactionMode(),
                publicError
            )
        );
        return saveConversation(
            acceptedTurn,
            taskId,
            publicError.message(),
            null,
            null,
            null,
            null,
            List.of(),
            outcome,
            failureDetails
        );
    }

    private Mono<RagQueryResponse> processPreparedAsync(PreparedRagTurn prepared, UUID taskId) {
        RagQueryRequest request = prepared.request();
        AcceptedUserTurn acceptedTurn = prepared.acceptedTurn();
        long startedNanos = routeMetrics.start();

        return directAnswer(prepared)
            .flatMap(fastAnswer -> {
                routeMetrics.recordRoute(
                    request,
                    routeDecisionService.routeForFastAnswer(fastAnswer),
                    startedNanos
                );
                RagQueryResponse response = response(fastAnswer, acceptedTurn.sessionId());
                return saveConversation(
                        acceptedTurn,
                        taskId,
                        fastAnswer.answer(),
                        fastAnswer.finalPrompt(),
                        fastAnswer.modelName(),
                        fastAnswer.totalTokens(),
                        fastAnswer.durationMs(),
                        fastAnswer.sourceCitations()
                    )
                    .then(cacheReusableResponse(request, fastAnswer))
                    .thenReturn(response);
            })
            .switchIfEmpty(Mono.defer(() -> {
                routeMetrics.recordFallback(
                    request,
                    "FAST_PATH",
                    RagFastRouteMetrics.REASON_FAST_PATH_MISS_OR_INELIGIBLE
                );
                return findExactCachedAnswer(request)
                    .flatMap(cached -> cachedResponse(
                        acceptedTurn,
                        request,
                        taskId,
                        cached,
                        EXACT_CACHE_MODEL_NAME,
                        RagFastRouteMetrics.ROUTE_EXACT_CACHE,
                        startedNanos
                    ));
            }))
            .switchIfEmpty(Mono.defer(() -> {
                routeMetrics.recordFallback(
                    request,
                    RagFastRouteMetrics.ROUTE_EXACT_CACHE,
                    routeDecisionService.cacheMissReason(request)
                );
                return findCachedAnswer(request)
                    .flatMap(cached -> cachedResponse(
                        acceptedTurn,
                        request,
                        taskId,
                        cached,
                        SEMANTIC_CACHE_MODEL_NAME,
                        RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE,
                        startedNanos
                    ));
            }))
            .switchIfEmpty(Mono.defer(() -> {
                routeMetrics.recordFallback(
                    request,
                    RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE,
                    routeDecisionService.cacheMissReason(request)
                );
                List<Message> messages = historyWithCurrentQuery(prepared);
                return ragPipelineOrchestrator.queryAsync(
                        prepared.projectId(),
                        request.query(),
                        messages,
                        request.topK(),
                        request.similarityThreshold(),
                        acceptedTurn.sessionId(),
                        taskId,
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.modelName()
                    )
                    .flatMap(ragAnswer -> {
                        routeMetrics.recordRoute(
                            request,
                            RagFastRouteMetrics.ROUTE_FULL_RAG_FALLBACK,
                            startedNanos
                        );
                        return saveConversation(
                                acceptedTurn,
                                taskId,
                                ragAnswer.answer(),
                                ragAnswer.finalPrompt(),
                                ragAnswer.modelName(),
                                ragAnswer.totalTokens(),
                                ragAnswer.durationMs(),
                                ragAnswer.sourceCitations()
                            )
                            .then(cacheResponse(request, ragAnswer))
                            .thenReturn(response(ragAnswer, acceptedTurn.sessionId()));
                    });
            }));
    }

    private Flux<StreamingResponsePart> processPreparedStream(
        PreparedRagTurn prepared,
        UUID taskId
    ) {
        RagQueryRequest request = prepared.request();
        AcceptedUserTurn acceptedTurn = prepared.acceptedTurn();
        long startedNanos = routeMetrics.start();

        return directAnswer(prepared)
            .flatMapMany(answer -> streamFastAnswer(
                acceptedTurn,
                request,
                taskId,
                answer,
                startedNanos
            ))
            .switchIfEmpty(Flux.defer(() -> {
                routeMetrics.recordFallback(
                    request,
                    "FAST_PATH",
                    RagFastRouteMetrics.REASON_FAST_PATH_MISS_OR_INELIGIBLE
                );
                return findExactCachedAnswer(request)
                    .flatMapMany(cached -> streamCachedAnswer(
                        acceptedTurn,
                        request,
                        taskId,
                        cached,
                        RagFastRouteMetrics.ROUTE_EXACT_CACHE,
                        EXACT_CACHE_MODEL_NAME,
                        startedNanos
                    ));
            }))
            .switchIfEmpty(Flux.defer(() -> {
                routeMetrics.recordFallback(
                    request,
                    RagFastRouteMetrics.ROUTE_EXACT_CACHE,
                    routeDecisionService.cacheMissReason(request)
                );
                return findCachedAnswer(request)
                    .flatMapMany(cached -> streamCachedAnswer(
                        acceptedTurn,
                        request,
                        taskId,
                        cached,
                        RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE,
                        SEMANTIC_CACHE_MODEL_NAME,
                        startedNanos
                    ));
            }))
            .switchIfEmpty(Flux.defer(() -> {
                routeMetrics.recordFallback(
                    request,
                    RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE,
                    routeDecisionService.cacheMissReason(request)
                );
                return streamFullAnswer(prepared, taskId, startedNanos);
            }));
    }

    private Mono<RagQueryResponse> cachedResponse(
        AcceptedUserTurn acceptedTurn,
        RagQueryRequest request,
        UUID taskId,
        RagAnswer cached,
        String modelName,
        String route,
        long startedNanos
    ) {
        routeMetrics.recordRoute(request, route, startedNanos);
        long durationMs = elapsedMs(startedNanos);
        RagQueryResponse response = new RagQueryResponse(
            cached.answer(),
            cached.sourceCitations(),
            acceptedTurn.sessionId(),
            cached.queryFormationHistory(),
            "FROM_CACHE",
            cached.trustScoreReport(),
            cached.validationReport(),
            null,
            durationMs,
            modelName
        );
        return saveConversation(
                acceptedTurn,
                taskId,
                cached.answer(),
                "FROM_CACHE",
                modelName,
                null,
                durationMs,
                cached.sourceCitations()
            )
            .thenReturn(response);
    }

    private Flux<StreamingResponsePart> streamCachedAnswer(
        AcceptedUserTurn acceptedTurn,
        RagQueryRequest request,
        UUID taskId,
        RagAnswer cached,
        String route,
        String modelName,
        long startedNanos
    ) {
        routeMetrics.recordRoute(request, route, startedNanos);
        long durationMs = elapsedMs(startedNanos);
        return Flux.concat(
            Flux.just(
                new StreamingResponsePart.Content(cached.answer()),
                new StreamingResponsePart.Sources(
                    cached.sourceCitations(),
                    cached.queryFormationHistory(),
                    "FROM_CACHE"
                ),
                new StreamingResponsePart.Statistics(modelName, null, durationMs, null, false)
            ),
            Mono.defer(() -> saveConversation(
                    acceptedTurn,
                    taskId,
                    cached.answer(),
                    "FROM_CACHE",
                    modelName,
                    null,
                    durationMs,
                    cached.sourceCitations()
                )
                .thenReturn(new StreamingResponsePart.Done("RAG-ответ из кеша сохранен.")))
        );
    }

    private Flux<StreamingResponsePart> streamFastAnswer(
        AcceptedUserTurn acceptedTurn,
        RagQueryRequest request,
        UUID taskId,
        RagAnswer answer,
        long startedNanos
    ) {
        routeMetrics.recordRoute(
            request,
            routeDecisionService.routeForFastAnswer(answer),
            startedNanos
        );
        return Flux.concat(
            Flux.just(
                new StreamingResponsePart.Content(answer.answer()),
                new StreamingResponsePart.Sources(
                    answer.sourceCitations(),
                    answer.queryFormationHistory(),
                    answer.finalPrompt()
                ),
                new StreamingResponsePart.Statistics(
                    answer.modelName(),
                    answer.totalTokens(),
                    answer.durationMs(),
                    null,
                    answer.totalTokens() != null && answer.totalTokens() > 0
                )
            ),
            Mono.defer(() -> saveConversation(
                    acceptedTurn,
                    taskId,
                    answer.answer(),
                    answer.finalPrompt(),
                    answer.modelName(),
                    answer.totalTokens(),
                    answer.durationMs(),
                    answer.sourceCitations()
                )
                .then(cacheReusableResponse(request, answer))
                .thenReturn(new StreamingResponsePart.Done("Быстрый RAG-ответ сохранен.")))
        );
    }

    private Flux<StreamingResponsePart> streamFullAnswer(
        PreparedRagTurn prepared,
        UUID taskId,
        long startedNanos
    ) {
        RagQueryRequest request = prepared.request();
        AcceptedUserTurn acceptedTurn = prepared.acceptedTurn();
        StringBuilder fullResponse = new StringBuilder();
        AtomicBoolean responseSaveStarted = new AtomicBoolean(false);
        AtomicReference<String> finalPrompt = new AtomicReference<>();
        AtomicReference<String> modelName = new AtomicReference<>();
        AtomicReference<Integer> totalTokens = new AtomicReference<>();
        AtomicReference<Long> durationMs = new AtomicReference<>();
        AtomicBoolean fullRouteRecorded = new AtomicBoolean(false);
        AtomicReference<List<SourceCitation>> citations = new AtomicReference<>(List.of());
        long startTime = System.currentTimeMillis();

        return ragPipelineOrchestrator.queryStream(
                prepared.projectId(),
                request.query(),
                historyWithCurrentQuery(prepared),
                request.topK(),
                request.similarityThreshold(),
                acceptedTurn.sessionId(),
                taskId,
                request.fileIds(),
                request.knowledgePageIds(),
                request.modelName()
            )
            .doOnNext(part -> {
                if (part instanceof StreamingResponsePart.Content content) {
                    fullResponse.append(content.text());
                } else if (part instanceof StreamingResponsePart.Sources sources) {
                    citations.set(sources.sources() == null ? List.of() : sources.sources());
                    finalPrompt.set(sources.finalPrompt());
                } else if (part instanceof StreamingResponsePart.Statistics statistics) {
                    modelName.set(statistics.model());
                    totalTokens.set(statistics.totalTokens());
                    durationMs.set(statistics.durationMs());
                    if (fullRouteRecorded.compareAndSet(false, true)) {
                        routeMetrics.recordRoute(
                            request,
                            RagFastRouteMetrics.ROUTE_FULL_RAG_FALLBACK,
                            startedNanos
                        );
                    }
                }
            })
            .concatWith(Mono.defer(() -> {
                String answer = stableAnswer(fullResponse.toString(), citations.get(), request.query());
                if (answer == null || answer.isBlank()) {
                    return Mono.just(new StreamingResponsePart.Done("Ответ завершен без содержимого."));
                }
                responseSaveStarted.set(true);
                return saveConversation(
                        acceptedTurn,
                        taskId,
                        answer,
                        finalPrompt.get(),
                        modelName.get(),
                        totalTokens.get(),
                        durationMs.get(),
                        citations.get()
                    )
                    .thenReturn(new StreamingResponsePart.Done("Ответ сохранен."));
            }))
            .doFinally(signalType -> {
                if (signalType == SignalType.CANCEL && responseSaveStarted.compareAndSet(false, true)) {
                    savePartialStreamResponse(
                        acceptedTurn,
                        taskId,
                        fullResponse.toString(),
                        finalPrompt.get(),
                        modelName.get(),
                        totalTokens.get(),
                        durationMs.get() == null
                            ? System.currentTimeMillis() - startTime
                            : durationMs.get(),
                        citations.get()
                    );
                }
            });
    }

    private void savePartialStreamResponse(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        String partialResponse,
        String finalPrompt,
        String modelName,
        Integer totalTokens,
        Long durationMs,
        List<SourceCitation> sourceCitations
    ) {
        String cleanAnswer = responseProcessor.extractFinalAnswer(partialResponse);
        if (cleanAnswer == null || cleanAnswer.isBlank()) {
            return;
        }
        Mono<Void> persistence = saveConversation(
            acceptedTurn,
            taskId,
            cleanAnswer,
            finalPrompt,
            modelName,
            totalTokens,
            durationMs,
            sourceCitations,
            TurnOutcome.PARTIAL
        );
        backgroundSupervisor.launch("rag-partial-response:" + taskId, persistence);
    }

    private Mono<Void> saveConversation(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        String answer,
        String finalPrompt,
        String modelName,
        Integer totalTokens,
        Long durationMs,
        List<SourceCitation> sourceCitations
    ) {
        return saveConversation(
            acceptedTurn, taskId, answer, finalPrompt, modelName, totalTokens,
            durationMs, sourceCitations, TurnOutcome.SUCCEEDED
        );
    }

    private Mono<Void> saveConversation(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        String answer,
        String finalPrompt,
        String modelName,
        Integer totalTokens,
        Long durationMs,
        List<SourceCitation> sourceCitations,
        TurnOutcome outcome
    ) {
        return saveConversation(
            acceptedTurn, taskId, answer, finalPrompt, modelName, totalTokens,
            durationMs, sourceCitations, outcome, null
        );
    }

    private Mono<Void> saveConversation(
        AcceptedUserTurn acceptedTurn,
        UUID taskId,
        String answer,
        String finalPrompt,
        String modelName,
        Integer totalTokens,
        Long durationMs,
        List<SourceCitation> sourceCitations,
        TurnOutcome outcome,
        AssistantFailureDetails failureDetails
    ) {
        List<SourceCitation> citations = sourceCitations == null ? List.of() : sourceCitations;
        AssistantPayload payload = new AssistantPayload(
            answer,
            finalPrompt,
            new ModelUsage(modelName, null, null, totalTokens, durationMs),
            List.of(),
            failureDetails
        );
        boolean fullFileInventory = FastRagFileInventoryIntent.matches(acceptedTurn.userContent())
                && !FastRagFileInventoryIntent.excludesSelectedSources(acceptedTurn.userContent());
        boolean directRag = !fullFileInventory
                && DirectRagEvidenceCommitService.supports(acceptedTurn, citations);
        boolean provenanceFollowUp = DirectRagEvidenceCommitService.supportsFollowUp(acceptedTurn, citations);
        if (outcome != TurnOutcome.SUCCEEDED
                || failureDetails != null
                || !directRag && !provenanceFollowUp) {
            return turnWriter.save(SaveTurnCommand.conversation(
                    acceptedTurn,
                    taskId,
                    payload,
                    citations,
                    outcome
                ))
                .then();
        }
        Mono<DirectRagEvidenceCommitService.PreparedEvidenceCommit> preparation = directRag
                ? directRagEvidenceCommitService.prepare(acceptedTurn, taskId, citations)
                : directRagEvidenceCommitService.prepareFollowUp(acceptedTurn, taskId, citations);
        return preparation
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Eligible direct RAG turn did not produce an evidence manifest"
                )))
                .flatMap(prepared -> turnWriter.save(SaveTurnCommand.runtime(
                        acceptedTurn,
                        taskId,
                        payload,
                        prepared.correlation(),
                        prepared.evidenceIds(),
                        AgentRuntimeStatus.COMPLETED,
                        false
                )))
                .then();
    }

    private Mono<Void> ensureSourcesReady(PreparedRagTurn prepared) {
        return Mono.defer(() -> {
            String query = prepared.request().query();
            if (FastRagFileInventoryIntent.matches(query)
                    && !FastRagFileInventoryIntent.excludesSelectedSources(query)) {
                return Mono.empty();
            }
            com.svedentsov.qa.orchestration.runtime.source.SourceResolutionException failure =
                    prepared.acceptedTurn().sourceContext().runtimeReadinessFailure();
            return failure == null ? Mono.empty() : Mono.error(failure);
        });
    }

    private Mono<RagAnswer> directAnswer(PreparedRagTurn prepared) {
        return provenanceFollowUpService.answer(prepared.acceptedTurn())
                .switchIfEmpty(ensureSourcesReady(prepared)
                        .then(fastRagAnswerService.answer(prepared.request())));
    }

    private Mono<Void> cacheReusableResponse(RagQueryRequest request, RagAnswer answer) {
        return RagProvenanceFollowUpService.PROMPT_MARKER.equals(answer.finalPrompt())
                ? Mono.empty()
                : cacheResponse(request, answer);
    }

    private Mono<PreparedRagTurn> prepare(AssistantTurnRequest request) {
        Objects.requireNonNull(request, "request");
        UUID projectId = projectId(request);
        if (projectId == null) {
            return Mono.error(new ProcessingException("RAG_PROJECT_ID_REQUIRED"));
        }
        return conversationSessionService.findOrCreateSession(request.sessionId())
            .flatMap(session -> {
                AssistantTurnRequest sessionRequest = withSessionId(request, session.getSessionId());
                return chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                    .map(history -> history == null ? List.<Message>of() : List.copyOf(history))
                    .flatMap(history -> turnAcceptanceService.accept(acceptCommand(sessionRequest))
                        .map(acceptedTurn -> {
                            AssistantTurnRequest effectiveRequest = acceptedTurn.effectiveRequest(sessionRequest);
                            return new PreparedRagTurn(
                                ragRequest(effectiveRequest),
                                projectId,
                                acceptedTurn,
                                history
                            );
                        }));
            });
    }

    private Mono<PreparedRagTurn> prepareAccepted(
        AcceptedUserTurn acceptedTurn,
        AssistantTurnRequest request
    ) {
        AcceptedUserTurn accepted = Objects.requireNonNull(acceptedTurn, "acceptedTurn");
        AssistantTurnRequest original = Objects.requireNonNull(request, "request");
        UUID projectId = projectId(original);
        if (projectId == null) {
            return Mono.error(new ProcessingException("RAG_PROJECT_ID_REQUIRED"));
        }
        if (!Objects.equals(accepted.sessionId(), original.sessionId())) {
            return Mono.error(new IllegalArgumentException(
                "Accepted turn and RAG request must belong to the same session"
            ));
        }
        AssistantTurnRequest effective = accepted.effectiveRequest(original);
        return chatHistoryService.getLastNMessages(accepted.sessionId(), 11)
            .map(history -> history == null ? List.<Message>of() : priorHistory(history, accepted))
            .map(history -> new PreparedRagTurn(
                ragRequest(effective),
                projectId,
                accepted,
                history
            ));
    }

    private List<Message> priorHistory(List<Message> history, AcceptedUserTurn acceptedTurn) {
        List<Message> prior = new ArrayList<>(history);
        for (int index = prior.size() - 1; index >= 0; index--) {
            Message message = prior.get(index);
            if (message instanceof UserMessage
                    && Objects.equals(message.getText(), acceptedTurn.userContent())) {
                prior.remove(index);
                break;
            }
        }
        return List.copyOf(prior);
    }

    private AcceptTurnCommand acceptCommand(AssistantTurnRequest request) {
        return new AcceptTurnCommand(
            request.sessionId(),
            request.clientTurnId(),
            request.parentMessageId(),
            request.query(),
            request.fileIds(),
            request.knowledgePageIds(),
            request.promptUsages(),
            request.mode()
        );
    }

    private AssistantTurnRequest withSessionId(AssistantTurnRequest request, UUID sessionId) {
        if (Objects.equals(request.sessionId(), sessionId)) {
            return request;
        }
        return new AssistantTurnRequest(
            request.query(),
            sessionId,
            request.parentMessageId(),
            request.context(),
            request.history(),
            request.ragOptions(),
            request.openApiSource(),
            request.fileIds(),
            request.knowledgePageIds(),
            request.promptUsages(),
            request.agentMentions(),
            request.modelName(),
            request.mode(),
            request.clientTurnId()
        );
    }

    private RagQueryRequest ragRequest(AssistantTurnRequest request) {
        Integer topK = request.ragOptions() == null ? null : request.ragOptions().topK();
        Double threshold = request.ragOptions() == null
            ? null
            : request.ragOptions().similarityThreshold();
        return new RagQueryRequest(
            effectiveRagQuery(request), request.sessionId(), request.parentMessageId(), topK, threshold,
            request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
            request.modelName(), request.clientTurnId());
    }

    private UUID projectId(AssistantTurnRequest request) {
        return request == null || request.ragOptions() == null
            ? null
            : request.ragOptions().projectId();
    }

    private String effectiveRagQuery(AssistantTurnRequest request) {
        if (request.query() != null && !request.query().isBlank()) {
            return request.query();
        }
        int fileCount = request.fileIds() == null ? 0 : request.fileIds().size();
        int pageCount = request.knowledgePageIds() == null ? 0 : request.knowledgePageIds().size();
        int sourceCount = fileCount + pageCount;
        if (sourceCount == 0) {
            return request.query();
        }
        if (sourceCount == 1) {
            return fileCount == 1
                ? "Что содержится в выбранном файле?"
                : "Что содержится на выбранной странице?";
        }
        return "Что содержится в выбранных источниках?";
    }

    private AssistantStreamEvent toAssistantEvent(StreamingResponsePart part) {
        return switch (part) {
            case StreamingResponsePart.Content value -> new AssistantStreamEvent.Content(value.text());
            case StreamingResponsePart.Sources value -> new AssistantStreamEvent.Sources(
                value.sources() == null ? null : value.sources().stream().map(source ->
                    new AssistantSourceCitation(
                        source.sourceName(),
                        source.textSnippet(),
                        transportMetadata(source.metadata()),
                        source.chunkId(),
                        source.similarityScore() == null ? null : source.similarityScore().doubleValue()
                    )).toList(),
                value.queryFormationHistory() == null ? null : value.queryFormationHistory().stream().map(step ->
                    new AssistantQueryStep(step.stepName(), step.description(), step.result())).toList(),
                value.finalPrompt());
            case StreamingResponsePart.Done value -> new AssistantStreamEvent.Done(value.message());
            case StreamingResponsePart.Error ignored -> OrchestrationErrorFactory.assistantOf(
                AssistantErrorCode.PROVIDER_FAILURE, "Сервис ИИ не смог сформировать ответ.");
            case StreamingResponsePart.Statistics value -> new AssistantStreamEvent.Statistics(
                value.model(), value.totalTokens(), value.durationMs(), value.tokensPerSecond(),
                value.tokenMetricsApplicable());
        };
    }

    /**
     * A legacy index audit revision is numeric and intentionally has no Source Registry lineage.
     * Do not expose its historical {@code version_id} alias as if it were a canonical version UUID;
     * {@code source_version} and {@code index_version_id} retain the diagnostic index revision.
     */
    private static Map<String, Object> transportMetadata(Map<String, Object> metadata) {
        if (!isLegacyIndexVersionOnly(metadata)) {
            return metadata;
        }
        Map<String, Object> sanitized = new LinkedHashMap<>(metadata);
        sanitized.remove("version_id");
        return Map.copyOf(sanitized);
    }

    private static boolean isLegacyIndexVersionOnly(Map<String, Object> metadata) {
        if (metadata == null
            || metadata.containsKey("versionId")
            || metadata.containsKey("sourceId")
            || metadata.containsKey("source_id")
            || metadata.containsKey("contentHash")
            || metadata.containsKey("content_hash")) {
            return false;
        }
        Object version = metadata.get("version_id");
        return sameLegacyIndexVersion(version, metadata.get("source_version"))
            && sameLegacyIndexVersion(version, metadata.get("index_version_id"));
    }

    private static boolean sameLegacyIndexVersion(Object first, Object second) {
        String left = normalizedLegacyIndexVersion(first);
        String right = normalizedLegacyIndexVersion(second);
        return left != null && left.equals(right);
    }

    private static String normalizedLegacyIndexVersion(Object value) {
        String text = value == null ? null : String.valueOf(value).trim();
        if (text == null || !text.matches("^[0-9]+$")) {
            return null;
        }
        return text.replaceFirst("^0+(?!$)", "");
    }

    private Flux<AssistantStreamEvent> handleStreamError(Throwable error) {
        Throwable cause = error.getCause() == null ? error : error.getCause();
        if (cause instanceof CancellationException || cause instanceof IOException) {
            log.warn("Поток RAG был прерван клиентом: {}",
                com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer.errorSummary(cause));
            return Flux.empty();
        }
        if (cause instanceof CallNotPermittedException) {
            log.error("Предохранитель запросов открыт. Запрос отклонен: {}",
                com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer.errorSummary(cause));
        } else if (cause instanceof TimeoutException) {
            log.error("Таймаут запроса к ИИ: {}",
                com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer.errorSummary(cause));
        } else {
            log.error("Ошибка в потоке RAG: {}",
                com.svedentsov.qa.orchestration.runtime.AgentRuntimeLogSanitizer.errorSummary(error));
        }
        return Flux.just(OrchestrationErrorFactory.assistantFrom(error));
    }

    private void logRequestDetails(AssistantTurnRequest request, UUID taskId) {
        log.info("Обработка RAG-задачи {}. Файлы: {}, страницы знаний: {}",
            taskId,
            request.fileIds() == null ? 0 : request.fileIds().size(),
            request.knowledgePageIds() == null ? "[]" : request.knowledgePageIds());
    }

    private List<Message> historyWithCurrentQuery(PreparedRagTurn prepared) {
        List<Message> messages = new ArrayList<>(prepared.history());
        messages.add(new UserMessage(prepared.request().query()));
        return messages;
    }

    private RagQueryResponse response(RagAnswer answer, UUID sessionId) {
        return new RagQueryResponse(
            answer.answer(),
            answer.sourceCitations(),
            sessionId,
            answer.queryFormationHistory(),
            answer.finalPrompt(),
            answer.trustScoreReport(),
            answer.validationReport(),
            answer.totalTokens(),
            answer.durationMs(),
            answer.modelName()
        );
    }

    private String stableAnswer(
        String rawAnswer,
        List<SourceCitation> sourceCitations,
        String query
    ) {
        String cleanAnswer = responseProcessor.extractFinalAnswer(rawAnswer);
        return responseProcessor.stabilizeFinalAnswerFromSources(
            cleanAnswer,
            sourceCitations == null ? List.of() : sourceCitations,
            query
        );
    }

    private long elapsedMs(long startedNanos) {
        return Math.max(1L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private Mono<RagAnswer> findCachedAnswer(RagQueryRequest request) {
        return !routeDecisionService.shouldUseCache(request)
            ? Mono.empty()
            : semanticCacheService.findCachedAnswer(
                request.query(),
                routeDecisionService.cacheNamespace(request)
            );
    }

    private Mono<RagAnswer> findExactCachedAnswer(RagQueryRequest request) {
        return !routeDecisionService.shouldUseCache(request)
            ? Mono.empty()
            : semanticCacheService.findExactCachedAnswer(
                request.query(),
                routeDecisionService.cacheNamespace(request)
            );
    }

    private Mono<Void> cacheResponse(RagQueryRequest request, RagAnswer answer) {
        if (!routeDecisionService.shouldUseCache(request)) {
            return Mono.empty();
        }
        return semanticCacheService.cacheResponse(
                request.query(),
                routeDecisionService.cacheNamespace(request),
                answer
            )
            .then();
    }

    private record PreparedRagTurn(
        RagQueryRequest request,
        UUID projectId,
        AcceptedUserTurn acceptedTurn,
        List<Message> history
    ) {
        private PreparedRagTurn {
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(projectId, "projectId");
            Objects.requireNonNull(acceptedTurn, "acceptedTurn");
            history = List.copyOf(history == null ? List.of() : history);
        }
    }
}
