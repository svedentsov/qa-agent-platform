package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.model.ChatSession;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
import com.svedentsov.qa.rag.fast.RagRouteDecisionService;
import com.svedentsov.qa.rag.observability.RagFastRouteMetrics;
import com.svedentsov.qa.rag.pipeline.steps.RagPipelineOrchestrator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.core.scheduler.Schedulers;
import reactor.util.context.ContextView;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Описывает вложенный компонент RAG Application Service, используемый в контуре универсального агентского workflow.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RagApplicationService {

    private static final String EXACT_CACHE_MODEL_NAME = "exact-cache";
    private static final String SEMANTIC_CACHE_MODEL_NAME = "semantic-cache";

    private final RagPipelineOrchestrator ragPipelineOrchestrator;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;
    private final SemanticCacheService semanticCacheService;
    private final RagResponseProcessor responseProcessor;
    private final FastRagAnswerService fastRagAnswerService;
    private final RagFastRouteMetrics routeMetrics;
    private final RagRouteDecisionService routeDecisionService;

    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        long startedNanos = routeMetrics.start();
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> fastRagAnswerService.answer(request)
                        .flatMap(fastAnswer -> {
                            routeMetrics.recordRoute(request, routeDecisionService.routeForFastAnswer(fastAnswer), startedNanos);
                            RagQueryResponse response = new RagQueryResponse(fastAnswer.answer(), fastAnswer.sourceCitations(), session.getSessionId(), fastAnswer.queryFormationHistory(), fastAnswer.finalPrompt(), fastAnswer.trustScoreReport(), fastAnswer.validationReport(), fastAnswer.totalTokens(), fastAnswer.durationMs(), fastAnswer.modelName());
                            return respondWithSideEffects(
                                    response,
                                    dialogManager.saveTurnWithMetricsAndCitations(
                                                    session, request.query(), fastAnswer.answer(), taskId, fastAnswer.finalPrompt(),
                                                    fastAnswer.modelName(), fastAnswer.totalTokens(), fastAnswer.durationMs(),
                                                    request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                    fastAnswer.sourceCitations())
                                            .then(cacheResponse(request, fastAnswer)),
                                    "сохранить быстрый RAG-ответ"
                            );
                        })
                        .switchIfEmpty(Mono.defer(() -> {
                            routeMetrics.recordFallback(request, "FAST_PATH", RagFastRouteMetrics.REASON_FAST_PATH_MISS_OR_INELIGIBLE);
                            return findExactCachedAnswer(request)
                                    .flatMap(cached -> {
                                        routeMetrics.recordRoute(request, RagFastRouteMetrics.ROUTE_EXACT_CACHE, startedNanos);
                                        long durationMs = elapsedMs(startedNanos);
                                        RagQueryResponse response = cachedResponse(cached, session, EXACT_CACHE_MODEL_NAME, durationMs);
                                        return respondWithSideEffects(
                                                response,
                                                dialogManager.saveTurnWithMetricsAndCitations(
                                                                session, request.query(), cached.answer(), taskId, "FROM_CACHE",
                                                                EXACT_CACHE_MODEL_NAME, null, durationMs,
                                                                request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                                cached.sourceCitations()),
                                                "сохранить RAG-ответ из точного кеша"
                                        );
                                    });
                        }))
                        .switchIfEmpty(Mono.defer(() -> {
                            routeMetrics.recordFallback(request, RagFastRouteMetrics.ROUTE_EXACT_CACHE, routeDecisionService.cacheMissReason(request));
                            return findCachedAnswer(request)
                                    .flatMap(cached -> {
                                        routeMetrics.recordRoute(request, RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE, startedNanos);
                                        long durationMs = elapsedMs(startedNanos);
                                        RagQueryResponse response = cachedResponse(cached, session, SEMANTIC_CACHE_MODEL_NAME, durationMs);
                                        return respondWithSideEffects(
                                                response,
                                                dialogManager.saveTurnWithMetricsAndCitations(
                                                        session, request.query(), cached.answer(), taskId, "FROM_CACHE",
                                                        SEMANTIC_CACHE_MODEL_NAME, null, durationMs,
                                                        request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                        cached.sourceCitations()),
                                                "сохранить RAG-ответ из семантического кеша"
                                        );
                                    });
                        }))
                        .switchIfEmpty(Mono.defer(() -> {
                            routeMetrics.recordFallback(request, RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE, routeDecisionService.cacheMissReason(request));
                            return chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                                    .flatMap(history -> {
                                        List<Message> messages = new ArrayList<>(history);
                                        messages.add(new UserMessage(request.query()));
                                        return ragPipelineOrchestrator.queryAsync(
                                                        request.query(), messages, request.topK(), request.similarityThreshold(),
                                                        session.getSessionId(), taskId, request.fileIds(), request.knowledgePageIds(), request.modelName())
                                                .flatMap(ragAnswer -> {
                                                    routeMetrics.recordRoute(request, RagFastRouteMetrics.ROUTE_FULL_RAG_FALLBACK, startedNanos);
                                                    return dialogManager.saveTurnWithCitations(
                                                                    session, request.query(), ragAnswer.answer(), taskId, ragAnswer.finalPrompt(),
                                                                    request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                                    ragAnswer.sourceCitations())
                                                            .then(cacheResponse(request, ragAnswer))
                                                            .thenReturn(new RagQueryResponse(ragAnswer.answer(), ragAnswer.sourceCitations(), session.getSessionId(), ragAnswer.queryFormationHistory(), ragAnswer.finalPrompt(), ragAnswer.trustScoreReport(), ragAnswer.validationReport(), ragAnswer.totalTokens(), ragAnswer.durationMs(), ragAnswer.modelName()));
                                                });
                                    });
                        })));
    }

    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
        long startedNanos = routeMetrics.start();
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> fastRagAnswerService.answer(request)
                        .flatMapMany(fastAnswer -> streamFastAnswer(session, request, taskId, fastAnswer, startedNanos))
                        .switchIfEmpty(Flux.defer(() -> {
                            routeMetrics.recordFallback(request, "FAST_PATH", RagFastRouteMetrics.REASON_FAST_PATH_MISS_OR_INELIGIBLE);
                            return findExactCachedAnswer(request)
                                    .flatMapMany(cached -> streamCachedAnswer(
                                            session,
                                            request,
                                            taskId,
                                            cached,
                                            RagFastRouteMetrics.ROUTE_EXACT_CACHE,
                                            EXACT_CACHE_MODEL_NAME,
                                            startedNanos
                                    ));
                        }))
                        .switchIfEmpty(Flux.defer(() -> {
                            routeMetrics.recordFallback(request, RagFastRouteMetrics.ROUTE_EXACT_CACHE, routeDecisionService.cacheMissReason(request));
                            return findCachedAnswer(request)
                                    .flatMapMany(cached -> streamCachedAnswer(
                                            session,
                                            request,
                                            taskId,
                                            cached,
                                            RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE,
                                            SEMANTIC_CACHE_MODEL_NAME,
                                            startedNanos
                                    ));
                        }))
                        .switchIfEmpty(Flux.defer(() -> {
                            routeMetrics.recordFallback(request, RagFastRouteMetrics.ROUTE_SEMANTIC_CACHE, routeDecisionService.cacheMissReason(request));
                            final StringBuilder fullRes = new StringBuilder();
                            final AtomicBoolean responseSaveStarted = new AtomicBoolean(false);
                            final AtomicReference<String> finalPromptRef = new AtomicReference<>();
                            final AtomicReference<String> modelNameRef = new AtomicReference<>();
                            final AtomicReference<Integer> totalTokensRef = new AtomicReference<>();
                            final AtomicReference<Long> durationMsRef = new AtomicReference<>();
                            final AtomicBoolean fullRouteRecorded = new AtomicBoolean(false);
                            final AtomicReference<List<SourceCitation>> sourceCitationsRef = new AtomicReference<>(List.of());
                            final long startTime = System.currentTimeMillis();
                            return chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                                    .flatMapMany(history -> {
                                        List<Message> msgs = new ArrayList<>(history);
                                        msgs.add(new UserMessage(request.query()));
                                        return ragPipelineOrchestrator.queryStream(
                                                        request.query(), msgs, request.topK(), request.similarityThreshold(),
                                                        session.getSessionId(), taskId, request.fileIds(), request.knowledgePageIds(), request.modelName())
                                                .doOnNext(part -> {
                                                    if (part instanceof StreamingResponsePart.Content c) {
                                                        fullRes.append(c.text());
                                                    } else if (part instanceof StreamingResponsePart.Sources s) {
                                                        sourceCitationsRef.set(s.sources() != null ? s.sources() : List.of());
                                                        finalPromptRef.set(s.finalPrompt());
                                                    } else if (part instanceof StreamingResponsePart.Statistics stats) {
                                                        modelNameRef.set(stats.model());
                                                        totalTokensRef.set(stats.totalTokens());
                                                        durationMsRef.set(stats.durationMs());
                                                        if (fullRouteRecorded.compareAndSet(false, true)) {
                                                            routeMetrics.recordRoute(request, RagFastRouteMetrics.ROUTE_FULL_RAG_FALLBACK, startedNanos);
                                                        }
                                                    }
                                                })
                                                .concatWith(Mono.defer(() -> {
                                                    String cleanAnswer = responseProcessor.extractFinalAnswer(fullRes.toString());
                                                    cleanAnswer = responseProcessor.stabilizeFinalAnswerFromSources(cleanAnswer, sourceCitationsRef.get(), request.query());
                                                    responseSaveStarted.set(true);
                                                    Mono<Void> save = modelNameRef.get() != null || totalTokensRef.get() != null || durationMsRef.get() != null
                                                            ? dialogManager.saveTurnWithMetrics(
                                                                    session, request.query(), cleanAnswer, taskId, finalPromptRef.get(),
                                                                    modelNameRef.get(), totalTokensRef.get(), durationMsRef.get(),
                                                                    request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                                    null, sourceCitationsRef.get())
                                                            : dialogManager.saveTurnWithCitations(
                                                                    session, request.query(), cleanAnswer, taskId, finalPromptRef.get(),
                                                                    request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                                    sourceCitationsRef.get());
                                                    return save.thenReturn(new StreamingResponsePart.Done("Ответ сохранен."));
                                                }))
                                                .doFinally(signalType -> {
                                                    if (signalType == SignalType.CANCEL && responseSaveStarted.compareAndSet(false, true)) {
                                                        savePartialStreamResponse(
                                                                session,
                                                                request,
                                                                taskId,
                                                                fullRes.toString(),
                                                                finalPromptRef.get(),
                                                                modelNameRef.get(),
                                                                totalTokensRef.get(),
                                                                durationMsRef.get() != null ? durationMsRef.get() : System.currentTimeMillis() - startTime,
                                                                sourceCitationsRef.get()
                                                        );
                                                    }
                                                });
                                    });
                        })));
    }

    private RagQueryResponse cachedResponse(RagAnswer cached, ChatSession session, String modelName, long durationMs) {
        return new RagQueryResponse(
                cached.answer(),
                cached.sourceCitations(),
                session.getSessionId(),
                cached.queryFormationHistory(),
                "FROM_CACHE",
                cached.trustScoreReport(),
                cached.validationReport(),
                null,
                durationMs,
                modelName
        );
    }

    private Flux<StreamingResponsePart> streamCachedAnswer(
            ChatSession session,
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
                        new StreamingResponsePart.Sources(cached.sourceCitations(), cached.queryFormationHistory(), "FROM_CACHE"),
                        new StreamingResponsePart.Statistics(modelName, null, durationMs, null, false)
                ),
                Mono.defer(() -> dialogManager.saveTurnWithMetricsAndCitations(
                                session,
                                request.query(),
                                cached.answer(),
                                taskId,
                                "FROM_CACHE",
                                modelName,
                                null,
                                durationMs,
                                request.parentMessageId(),
                                request.fileIds(),
                                request.knowledgePageIds(),
                                request.promptUsages(),
                                cached.sourceCitations()
                        )
                        .thenReturn(new StreamingResponsePart.Done("RAG-ответ из кеша сохранен.")))
        );
    }

    private Flux<StreamingResponsePart> streamFastAnswer(
            ChatSession session,
            RagQueryRequest request,
            UUID taskId,
            RagAnswer answer,
            long startedNanos
    ) {
        routeMetrics.recordRoute(request, routeDecisionService.routeForFastAnswer(answer), startedNanos);
        return Flux.concat(
                Flux.just(
                new StreamingResponsePart.Content(answer.answer()),
                new StreamingResponsePart.Sources(answer.sourceCitations(), answer.queryFormationHistory(), answer.finalPrompt()),
                new StreamingResponsePart.Statistics(answer.modelName(), answer.totalTokens(), answer.durationMs(), null,
                        answer.totalTokens() != null && answer.totalTokens() > 0)
                ),
                Mono.defer(() -> dialogManager.saveTurnWithMetricsAndCitations(
                                session,
                                request.query(),
                                answer.answer(),
                                taskId,
                                answer.finalPrompt(),
                                answer.modelName(),
                                answer.totalTokens(),
                                answer.durationMs(),
                                request.parentMessageId(),
                                request.fileIds(),
                                request.knowledgePageIds(),
                                request.promptUsages(),
                                answer.sourceCitations()
                        )
                        .then(cacheResponse(request, answer))
                        .thenReturn(new StreamingResponsePart.Done("Быстрый RAG-ответ сохранен.")))
        );
    }

    private long elapsedMs(long startedNanos) {
        return Math.max(1L, (System.nanoTime() - startedNanos) / 1_000_000L);
    }

    private void savePartialStreamResponse(
            com.svedentsov.qa.chat.domain.model.ChatSession session,
            RagQueryRequest request,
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

        Mono<Void> save = modelName != null || totalTokens != null || durationMs != null
                ? dialogManager.saveTurnWithMetrics(
                        session,
                        request.query(),
                        cleanAnswer,
                        taskId,
                        finalPrompt,
                        modelName,
                        totalTokens,
                        durationMs,
                        request.parentMessageId(),
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.promptUsages(),
                        null,
                        sourceCitations
                )
                : dialogManager.saveTurnWithCitations(
                        session,
                        request.query(),
                        cleanAnswer,
                        taskId,
                        finalPrompt,
                        request.parentMessageId(),
                        request.fileIds(),
                        request.knowledgePageIds(),
                        request.promptUsages(),
                        sourceCitations
                );

        save.subscribeOn(Schedulers.boundedElastic())
                .subscribe(
                        null,
                        error -> log.warn("Не удалось сохранить частичный RAG-ответ для задачи {} после остановки потока: {}", taskId, error.getMessage(), error),
                        () -> log.info("Сохранен частичный RAG-ответ для задачи {} после остановки потока.", taskId)
                );
    }

    private Mono<RagAnswer> findCachedAnswer(RagQueryRequest request) {
        return !routeDecisionService.shouldUseCache(request)
                ? Mono.empty()
                : semanticCacheService.findCachedAnswer(request.query(), routeDecisionService.cacheNamespace(request));
    }

    private Mono<RagAnswer> findExactCachedAnswer(RagQueryRequest request) {
        return !routeDecisionService.shouldUseCache(request)
                ? Mono.empty()
                : semanticCacheService.findExactCachedAnswer(request.query(), routeDecisionService.cacheNamespace(request));
    }

    private Mono<Void> cacheResponse(RagQueryRequest request, RagAnswer answer) {
        if (!routeDecisionService.shouldUseCache(request)) {
            return Mono.empty();
        }
        return semanticCacheService.cacheResponse(request.query(), routeDecisionService.cacheNamespace(request), answer)
                .then();
    }

    private Mono<RagQueryResponse> respondWithSideEffects(RagQueryResponse response, Mono<Void> sideEffects, String action) {
        return Mono.deferContextual(contextView -> {
            runSideEffects(sideEffects, action, contextView);
            return Mono.just(response);
        });
    }

    private void runSideEffects(Mono<Void> sideEffects, String action, ContextView contextView) {
        sideEffects
                .subscribeOn(Schedulers.boundedElastic())
                .contextWrite(context -> context.putAll(contextView))
                .subscribe(
                        null,
                        error -> log.warn("Не удалось асинхронно выполнить действие '{}': {}", action, error.getMessage(), error)
                );
    }
}
