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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Сервис-фасад для RAG, адаптированный для реактивного стека.
 * Включает семантическое кеширование.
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
                    // 1. Проверяем семантический кеш ПЕРЕД выполнением дорогостоящего пайплайна
                    return semanticCacheService.findCachedAnswer(request.query())
                            .flatMap(cachedAnswer -> {
                                // Если нашли в кеше - сохраняем в историю и возвращаем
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
                                    // Если в кеше нет - идем по стандартному пути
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
                                                            // Сохраняем в историю чата
                                                            Mono<Void> saveHistoryMono = dialogManager.saveTurn(session, request.query(), ragAnswer.answer(), taskId, ragAnswer.finalPrompt());

                                                            // Асинхронно сохраняем в семантический кеш (не блокируем возврат ответа)
                                                            Mono<Void> cacheMono = semanticCacheService.cacheResponse(request.query(), ragAnswer).subscribeOn(reactor.core.scheduler.Schedulers.boundedElastic());

                                                            return saveHistoryMono.then(cacheMono).thenReturn(new RagQueryResponse(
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
     * Для потока кеширование работает так: если есть в кеше, отдаем сразу весь текст как один чанк.
     */
    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> {
                    // 1. Проверка кеша
                    return semanticCacheService.findCachedAnswer(request.query())
                            .flatMapMany(cachedAnswer -> {
                                return Flux.<StreamingResponsePart>concat(
                                        Flux.just(new StreamingResponsePart.Content(cachedAnswer.answer())),
                                        Flux.just(new StreamingResponsePart.Sources(cachedAnswer.sourceCitations(), List.of(), "FROM_CACHE")),
                                        Flux.just(new StreamingResponsePart.Done("Ответ получен из кеша"))
                                ).doOnComplete(() -> {
                                    // Сохраняем в историю
                                    dialogManager.saveTurn(session, request.query(), cachedAnswer.answer(), taskId, "FROM_CACHE").subscribe();
                                });
                            })
                            .switchIfEmpty(Flux.defer(() -> {
                                // Стандартный поток (Cache Miss)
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

                                                        // Сохраняем ход диалога
                                                        dialogManager.saveTurn(session, request.query(), cleanResponse, taskId, null)
                                                                .subscribe(null, error -> log.error("Ошибка при сохранении RAG-ответа", error));
                                                    });
                                        });
                            }));
                });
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
