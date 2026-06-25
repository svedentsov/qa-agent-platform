package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagAnswerService;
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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class RagApplicationService {

    private final RagPipelineOrchestrator ragPipelineOrchestrator;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;
    private final SemanticCacheService semanticCacheService;
    private final RagResponseProcessor responseProcessor;
    private final FastRagAnswerService fastRagAnswerService;

    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> findExactCachedAnswer(request)
                        .flatMap(cached -> dialogManager.saveTurnWithCitations(
                                        session, request.query(), cached.answer(), taskId, "FROM_CACHE",
                                        request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                        cached.sourceCitations())
                                .thenReturn(new RagQueryResponse(cached.answer(), cached.sourceCitations(), session.getSessionId(), cached.queryFormationHistory(), "FROM_CACHE", null, null, null, null, null)))
                        .switchIfEmpty(Mono.defer(() -> fastRagAnswerService.answer(request)
                                .flatMap(fastAnswer -> dialogManager.saveTurnWithMetricsAndCitations(
                                                session, request.query(), fastAnswer.answer(), taskId, fastAnswer.finalPrompt(),
                                                fastAnswer.modelName(), fastAnswer.totalTokens(), fastAnswer.durationMs(),
                                                request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                fastAnswer.sourceCitations())
                                        .then(Mono.fromRunnable(() -> cacheResponse(request, fastAnswer)))
                                        .thenReturn(new RagQueryResponse(fastAnswer.answer(), fastAnswer.sourceCitations(), session.getSessionId(), fastAnswer.queryFormationHistory(), fastAnswer.finalPrompt(), fastAnswer.trustScoreReport(), fastAnswer.validationReport(), fastAnswer.totalTokens(), fastAnswer.durationMs(), fastAnswer.modelName())))))
                        .switchIfEmpty(Mono.defer(() -> findCachedAnswer(request)
                                .flatMap(cached -> dialogManager.saveTurnWithCitations(
                                                session, request.query(), cached.answer(), taskId, "FROM_CACHE",
                                                request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                cached.sourceCitations())
                                        .thenReturn(new RagQueryResponse(cached.answer(), cached.sourceCitations(), session.getSessionId(), cached.queryFormationHistory(), "FROM_CACHE", null, null, null, null, null)))))
                        .switchIfEmpty(Mono.defer(() -> chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                                .flatMap(history -> {
                                    List<Message> messages = new ArrayList<>(history);
                                    messages.add(new UserMessage(request.query()));
                                            return ragPipelineOrchestrator.queryAsync(
                                                    request.query(), messages, request.topK(), request.similarityThreshold(),
                                                    session.getSessionId(), taskId, request.fileIds(), request.knowledgePageIds(), request.modelName())
                                            .flatMap(ragAnswer -> dialogManager.saveTurnWithCitations(
                                                            session, request.query(), ragAnswer.answer(), taskId, ragAnswer.finalPrompt(),
                                                            request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                                            ragAnswer.sourceCitations())
                                                    .then(Mono.fromRunnable(() -> cacheResponse(request, ragAnswer)))
                                                    .thenReturn(new RagQueryResponse(ragAnswer.answer(), ragAnswer.sourceCitations(), session.getSessionId(), ragAnswer.queryFormationHistory(), ragAnswer.finalPrompt(), ragAnswer.trustScoreReport(), ragAnswer.validationReport(), ragAnswer.totalTokens(), ragAnswer.durationMs(), ragAnswer.modelName())));
                                }))));
    }

    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> findExactCachedAnswer(request)
                        .flatMapMany(cached -> Flux.<StreamingResponsePart>concat(
                                Flux.just(new StreamingResponsePart.Content(cached.answer())),
                                Flux.just(new StreamingResponsePart.Sources(cached.sourceCitations(), List.of(), "FROM_CACHE")),
                                Flux.just(new StreamingResponsePart.Done("Ответ получен из кеша"))
                        ).concatWith(dialogManager.saveTurnWithCitations(session, request.query(), cached.answer(), taskId, "FROM_CACHE",
                                request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                cached.sourceCitations()).then(Mono.empty())))
                        .switchIfEmpty(Flux.defer(() -> fastRagAnswerService.answer(request)
                                .flatMapMany(fastAnswer -> streamFastAnswer(session, request, taskId, fastAnswer))))
                        .switchIfEmpty(Flux.defer(() -> findCachedAnswer(request)
                                .flatMapMany(cached -> Flux.<StreamingResponsePart>concat(
                                        Flux.just(new StreamingResponsePart.Content(cached.answer())),
                                        Flux.just(new StreamingResponsePart.Sources(cached.sourceCitations(), List.of(), "FROM_CACHE")),
                                        Flux.just(new StreamingResponsePart.Done("Ответ получен из кеша"))
                                ).concatWith(dialogManager.saveTurnWithCitations(session, request.query(), cached.answer(), taskId, "FROM_CACHE",
                                        request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages(),
                                        cached.sourceCitations()).then(Mono.empty())))))
                        .switchIfEmpty(Flux.defer(() -> {
                            final StringBuilder fullRes = new StringBuilder();
                            final AtomicBoolean responseSaveStarted = new AtomicBoolean(false);
                            final AtomicReference<String> finalPromptRef = new AtomicReference<>();
                            final AtomicReference<String> modelNameRef = new AtomicReference<>();
                            final AtomicReference<Integer> totalTokensRef = new AtomicReference<>();
                            final AtomicReference<Long> durationMsRef = new AtomicReference<>();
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

    private Flux<StreamingResponsePart> streamFastAnswer(
            com.svedentsov.qa.chat.domain.model.ChatSession session,
            RagQueryRequest request,
            UUID taskId,
            RagAnswer answer
    ) {
        return Flux.concat(
                Flux.just(
                new StreamingResponsePart.Content(answer.answer()),
                new StreamingResponsePart.Sources(answer.sourceCitations(), answer.queryFormationHistory(), answer.finalPrompt()),
                new StreamingResponsePart.Statistics(answer.modelName(), answer.totalTokens(), answer.durationMs(), null)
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
                        .then(Mono.fromRunnable(() -> cacheResponse(request, answer)))
                        .thenReturn(new StreamingResponsePart.Done("Fast RAG answer")))
        );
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
        return hasModelOverride(request)
                ? Mono.empty()
                : semanticCacheService.findCachedAnswer(request.query(), cacheNamespace(request));
    }

    private Mono<RagAnswer> findExactCachedAnswer(RagQueryRequest request) {
        return hasModelOverride(request)
                ? Mono.empty()
                : semanticCacheService.findExactCachedAnswer(request.query(), cacheNamespace(request));
    }

    private void cacheResponse(RagQueryRequest request, RagAnswer answer) {
        if (hasModelOverride(request)) {
            return;
        }
        semanticCacheService.cacheResponse(request.query(), cacheNamespace(request), answer)
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe();
    }

    private boolean hasModelOverride(RagQueryRequest request) {
        return request.modelName() != null && !request.modelName().isBlank();
    }

    private String cacheNamespace(RagQueryRequest request) {
        return "rag-v2"
                + "|topK=" + request.topK()
                + "|threshold=" + request.similarityThreshold()
                + "|files=" + sortedIds(request.fileIds())
                + "|knowledge=" + sortedIds(request.knowledgePageIds());
    }

    private String sortedIds(List<UUID> ids) {
        if (ids == null || ids.isEmpty()) {
            return "-";
        }
        return ids.stream()
                .map(UUID::toString)
                .sorted()
                .collect(Collectors.joining(","));
    }
}
