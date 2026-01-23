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

/**
 * Сервис-фасад для RAG, адаптированный для реактивного стека.
 */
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

    /**
     * Асинхронно обрабатывает RAG-запрос в режиме "запрос-ответ".
     */
    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session -> {
                    // 1. Проверяем семантический кеш
                    return semanticCacheService.findCachedAnswer(request.query())
                            .flatMap(cachedAnswer -> {
                                log.info("Cache Hit для запроса: {}", request.query());
                                return dialogManager.saveTurn(session, request.query(), cachedAnswer.answer(), taskId, "FROM_CACHE")
                                        .thenReturn(new RagQueryResponse(
                                                cachedAnswer.answer(),
                                                cachedAnswer.sourceCitations(),
                                                session.getSessionId(),
                                                cachedAnswer.queryFormationHistory(),
                                                "FROM_CACHE",
                                                null, null
                                        ));
                            })
                            .switchIfEmpty(Mono.defer(() ->
                                    // 2. Cache Miss - выполняем RAG
                                    getHistoryForLlm(session.getSessionId())
                                            .flatMap(history -> {
                                                List<Message> messagesForLlm = new ArrayList<>(history);
                                                messagesForLlm.add(new UserMessage(request.query()));

                                                return ragPipelineOrchestrator.queryAsync(
                                                                request.query(),
                                                                messagesForLlm,
                                                                request.topK(),
                                                                request.similarityThreshold(),
                                                                session.getSessionId(),
                                                                taskId
                                                        )
                                                        .flatMap(ragAnswer -> {
                                                            // Сохраняем в историю чата (критично для UX, делаем в цепочке)
                                                            Mono<Void> saveHistoryMono = dialogManager.saveTurn(session, request.query(), ragAnswer.answer(), taskId, ragAnswer.finalPrompt());

                                                            // Инициируем асинхронное кэширование (Fire-and-Forget)
                                                            // Не блокируем возврат ответа пользователю
                                                            triggerBackgroundCaching(request.query(), ragAnswer);

                                                            return saveHistoryMono.thenReturn(new RagQueryResponse(
                                                                    ragAnswer.answer(),
                                                                    ragAnswer.sourceCitations(),
                                                                    session.getSessionId(),
                                                                    ragAnswer.queryFormationHistory(),
                                                                    ragAnswer.finalPrompt(),
                                                                    ragAnswer.trustScoreReport(),
                                                                    ragAnswer.validationReport()
                                                            ));
                                                        });
                                            })
                            ));
                });
    }

    /**
     * Обрабатывает RAG-запрос в потоковом режиме.
     */
    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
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
                                    dialogManager.saveTurn(session, request.query(), cachedAnswer.answer(), taskId, "FROM_CACHE").subscribe();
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
                                                            taskId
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

                                                        dialogManager.saveTurn(session, request.query(), cleanResponse, taskId, null)
                                                                .subscribe(null, error -> log.error("Ошибка при сохранении RAG-ответа", error));

                                                        // TODO: Можно добавить кэширование и для стриминга,
                                                        // если собрать полный ответ и метаданные из стрима.
                                                    });
                                        });
                            }));
                });
    }

    /**
     * Запускает сохранение в кэш в фоновом режиме.
     */
    private void triggerBackgroundCaching(String query, com.example.ragollama.rag.domain.model.RagAnswer answer) {
        semanticCacheService.cacheResponse(query, answer)
                .subscribeOn(Schedulers.boundedElastic())
                .subscribe(
                        null,
                        error -> log.warn("Не удалось сохранить ответ в семантический кэш: {}", error.getMessage())
                );
    }

    private Mono<List<Message>> getHistoryForLlm(UUID sessionId) {
        return chatHistoryService.getLastNMessages(sessionId, 10);
    }

    private String extractFinalAnswer(String rawText) {
        if (rawText == null || rawText.isBlank()) return "";
        if (!rawText.trim().startsWith("{")) return rawText;

        try {
            String jsonBlock = jsonExtractorUtil.extractJsonBlock(rawText);
            if (jsonBlock.isEmpty()) return rawText;

            JsonNode rootNode = objectMapper.readTree(jsonBlock);
            if (rootNode.has("finalAnswer")) {
                return rootNode.get("finalAnswer").asText();
            }
        } catch (Exception e) {
            log.warn("Не удалось извлечь finalAnswer из JSON-ответа LLM.", e);
        }
        return rawText;
    }
}
