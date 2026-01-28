package com.example.ragollama.orchestration;

import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.rag.api.dto.RagQueryRequest;
import com.example.ragollama.rag.api.dto.RagQueryResponse;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.cache.SemanticCacheService;
import com.example.ragollama.rag.pipeline.steps.RagPipelineOrchestrator;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

@Service
@Slf4j
@RequiredArgsConstructor
public class RagApplicationService {

    private final RagPipelineOrchestrator ragPipelineOrchestrator;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final ObjectMapper objectMapper;
    private final SemanticCacheService semanticCacheService;

    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> {
                    return semanticCacheService.findCachedAnswer(request.query())
                            .flatMap(cachedAnswer -> {
                                log.info("Cache Hit для запроса: {}", request.query());
                                return dialogManager.saveTurn(
                                                session,
                                                request.query(),
                                                cachedAnswer.answer(),
                                                taskId,
                                                "FROM_CACHE",
                                                request.parentMessageId()
                                        )
                                        .thenReturn(new RagQueryResponse(
                                                cachedAnswer.answer(),
                                                cachedAnswer.sourceCitations(),
                                                session.getSessionId(),
                                                cachedAnswer.queryFormationHistory(),
                                                "FROM_CACHE",
                                                null, null, null, null, null // Метрики отсутствуют при кеше
                                        ));
                            })
                            .switchIfEmpty(Mono.defer(() ->
                                    getHistoryForLlm(session.getSessionId())
                                            .flatMap(history -> {
                                                List<Message> messagesForLlm = new ArrayList<>(history);
                                                messagesForLlm.add(new UserMessage(request.query()));

                                                // Здесь была ошибка с аргументами queryAsync
                                                return ragPipelineOrchestrator.queryAsync(
                                                                request.query(),
                                                                messagesForLlm,
                                                                request.topK(),
                                                                request.similarityThreshold(),
                                                                session.getSessionId(),
                                                                taskId,
                                                                request.fileIds() // Передаем ID файлов для фильтрации
                                                        )
                                                        .flatMap(ragAnswer -> {
                                                            Mono<Void> saveHistoryMono = dialogManager.saveTurn(
                                                                    session,
                                                                    request.query(),
                                                                    ragAnswer.answer(),
                                                                    taskId,
                                                                    ragAnswer.finalPrompt(),
                                                                    request.parentMessageId()
                                                            );

                                                            triggerBackgroundCaching(request.query(), ragAnswer);

                                                            return saveHistoryMono.thenReturn(new RagQueryResponse(
                                                                    ragAnswer.answer(),
                                                                    ragAnswer.sourceCitations(),
                                                                    session.getSessionId(),
                                                                    ragAnswer.queryFormationHistory(),
                                                                    ragAnswer.finalPrompt(),
                                                                    ragAnswer.trustScoreReport(),
                                                                    ragAnswer.validationReport(),
                                                                    ragAnswer.totalTokens(),
                                                                    ragAnswer.durationMs(),
                                                                    ragAnswer.modelName()
                                                            ));
                                                        });
                                            })
                            ));
                });
    }

    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
        // ... (метод без изменений)
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> {
                    return semanticCacheService.findCachedAnswer(request.query())
                            .flatMapMany(cachedAnswer -> {
                                log.info("Stream Cache Hit для запроса: {}", request.query());
                                return Flux.<StreamingResponsePart>concat(
                                        Flux.just(new StreamingResponsePart.Content(cachedAnswer.answer())),
                                        Flux.just(new StreamingResponsePart.Sources(cachedAnswer.sourceCitations(), List.of(), "FROM_CACHE")),
                                        Flux.just(new StreamingResponsePart.Done("Ответ получен из кеша"))
                                ).doOnComplete(() -> {
                                    dialogManager.saveTurn(
                                            session,
                                            request.query(),
                                            cachedAnswer.answer(),
                                            taskId,
                                            "FROM_CACHE",
                                            request.parentMessageId()
                                    ).subscribe();
                                });
                            })
                            .switchIfEmpty(Flux.defer(() -> {
                                final StringBuilder fullResponseBuilder = new StringBuilder();

                                return getHistoryForLlm(session.getSessionId())
                                        .flatMapMany(history -> {
                                            List<Message> messagesForLlm = new ArrayList<>(history);
                                            messagesForLlm.add(new UserMessage(request.query()));

                                            return ragPipelineOrchestrator.queryStream(
                                                            request.query(),
                                                            messagesForLlm,
                                                            request.topK(),
                                                            request.similarityThreshold(),
                                                            session.getSessionId(),
                                                            taskId,
                                                            request.fileIds()
                                                    )
                                                    .doOnNext(part -> {
                                                        if (part instanceof StreamingResponsePart.Content content) {
                                                            fullResponseBuilder.append(content.text());
                                                        }
                                                    })
                                                    .doFinally(signalType -> {
                                                        if (signalType == SignalType.CANCEL) {
                                                            log.warn("Поток для задачи {} был отменен клиентом.", taskId);
                                                        }
                                                        String rawResponse = fullResponseBuilder.toString();
                                                        String cleanResponse = extractFinalAnswer(rawResponse);

                                                        dialogManager.saveTurn(
                                                                session,
                                                                request.query(),
                                                                cleanResponse,
                                                                taskId,
                                                                null,
                                                                request.parentMessageId()
                                                        ).subscribe(null, error -> log.error("Ошибка при сохранении RAG-ответа", error));
                                                    });
                                        });
                            }));
                });
    }

    private void triggerBackgroundCaching(String query, com.example.ragollama.rag.domain.model.RagAnswer answer) {
        semanticCacheService.cacheResponse(query, answer)
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(null, error -> log.warn("Не удалось сохранить ответ в семантический кэш: {}", error.getMessage()));
    }

    private Mono<List<Message>> getHistoryForLlm(UUID sessionId) {
        return chatHistoryService.getLastNMessages(sessionId, 10);
    }

    private String extractFinalAnswer(String rawText) {
        if (rawText == null || rawText.isBlank()) return "";
        if (!rawText.trim().startsWith("{") && !rawText.contains("```json")) {
            return rawText;
        }

        String jsonBlock = jsonExtractorUtil.extractJsonBlock(rawText);

        if (!jsonBlock.isEmpty()) {
            try {
                JsonNode rootNode = objectMapper.readTree(jsonBlock);
                if (rootNode.has("finalAnswer")) {
                    return rootNode.get("finalAnswer").asText();
                }
            } catch (Exception e) {
                log.warn("Не удалось распарсить извлеченный JSON блок. Возвращается сырой текст. Ошибка: {}", e.getMessage());
            }
        }
        return rawText;
    }
}
