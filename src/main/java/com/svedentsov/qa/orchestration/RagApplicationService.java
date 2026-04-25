package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.rag.api.dto.RagQueryRequest;
import com.svedentsov.qa.rag.api.dto.RagQueryResponse;
import com.svedentsov.qa.rag.api.dto.StreamingResponsePart;
import com.svedentsov.qa.rag.cache.SemanticCacheService;
import com.svedentsov.qa.rag.domain.RagResponseProcessor;
import com.svedentsov.qa.rag.pipeline.steps.RagPipelineOrchestrator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class RagApplicationService {

    private final RagPipelineOrchestrator ragPipelineOrchestrator;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;
    private final SemanticCacheService semanticCacheService;
    private final RagResponseProcessor responseProcessor;

    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> semanticCacheService.findCachedAnswer(request.query())
                        .flatMap(cached -> dialogManager.saveTurn(
                                        session, request.query(), cached.answer(), taskId, "FROM_CACHE",
                                        request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages())
                                .thenReturn(new RagQueryResponse(cached.answer(), cached.sourceCitations(), session.getSessionId(), cached.queryFormationHistory(), "FROM_CACHE", null, null, null, null, null)))
                        .switchIfEmpty(Mono.defer(() -> chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                                .flatMap(history -> {
                                    List<Message> messages = new ArrayList<>(history);
                                    messages.add(new UserMessage(request.query()));
                                    return ragPipelineOrchestrator.queryAsync(
                                                    request.query(), messages, request.topK(), request.similarityThreshold(),
                                                    session.getSessionId(), taskId, request.fileIds(), request.knowledgePageIds())
                                            .flatMap(ragAnswer -> dialogManager.saveTurn(
                                                            session, request.query(), ragAnswer.answer(), taskId, ragAnswer.finalPrompt(),
                                                            request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages())
                                                    .then(Mono.fromRunnable(() -> semanticCacheService.cacheResponse(request.query(), ragAnswer).subscribeOn(Schedulers.boundedElastic()).subscribe()))
                                                    .thenReturn(new RagQueryResponse(ragAnswer.answer(), ragAnswer.sourceCitations(), session.getSessionId(), ragAnswer.queryFormationHistory(), ragAnswer.finalPrompt(), ragAnswer.trustScoreReport(), ragAnswer.validationReport(), ragAnswer.totalTokens(), ragAnswer.durationMs(), ragAnswer.modelName())));
                                }))));
    }

    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> semanticCacheService.findCachedAnswer(request.query())
                        .flatMapMany(cached -> Flux.<StreamingResponsePart>concat(
                                Flux.just(new StreamingResponsePart.Content(cached.answer())),
                                Flux.just(new StreamingResponsePart.Sources(cached.sourceCitations(), List.of(), "FROM_CACHE")),
                                Flux.just(new StreamingResponsePart.Done("Ответ получен из кеша"))
                        ).doOnComplete(() -> dialogManager.saveTurn(session, request.query(), cached.answer(), taskId, "FROM_CACHE", request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages()).subscribe()))
                        .switchIfEmpty(Flux.defer(() -> {
                            final StringBuilder fullRes = new StringBuilder();
                            return chatHistoryService.getLastNMessages(session.getSessionId(), 10)
                                    .flatMapMany(history -> {
                                        List<Message> msgs = new ArrayList<>(history);
                                        msgs.add(new UserMessage(request.query()));
                                        return ragPipelineOrchestrator.queryStream(
                                                        request.query(), msgs, request.topK(), request.similarityThreshold(),
                                                        session.getSessionId(), taskId, request.fileIds(), request.knowledgePageIds())
                                                .doOnNext(part -> {
                                                    if (part instanceof StreamingResponsePart.Content c)
                                                        fullRes.append(c.text());
                                                })
                                                .doFinally(signal -> {
                                                    String cleanAnswer = responseProcessor.extractFinalAnswer(fullRes.toString());
                                                    dialogManager.saveTurn(session, request.query(), cleanAnswer, taskId, null, request.parentMessageId(), request.fileIds(), request.knowledgePageIds(), request.promptUsages()).subscribe();
                                                });
                                    });
                        })));
    }
}
