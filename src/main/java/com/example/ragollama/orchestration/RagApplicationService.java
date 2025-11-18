package com.example.ragollama.orchestration;

import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.rag.api.dto.RagQueryRequest;
import com.example.ragollama.rag.api.dto.RagQueryResponse;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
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
 * <p>
 * Добавлена логика очистки JSON-ответов перед сохранением в историю чата.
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

    /**
     * Асинхронно обрабатывает RAG-запрос в режиме "запрос-ответ".
     */
    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session ->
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
                                                // В queryAsync оркестратор уже возвращает очищенный ответ (RagAnswer.answer)
                                                // но мы используем его здесь для явности.
                                                return dialogManager.saveTurn(session, request.query(), ragAnswer.answer(), taskId, ragAnswer.finalPrompt())
                                                        .thenReturn(new RagQueryResponse(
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
                );
    }

    /**
     * Обрабатывает RAG-запрос в потоковом режиме.
     */
    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> {
                    // Используем StringBuilder для накопления сырого ответа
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
                                            // Очищаем ответ от JSON-обертки перед сохранением в БД
                                            String cleanResponse = extractFinalAnswer(rawResponse);

                                            dialogManager.saveTurn(session, request.query(), cleanResponse, taskId, null)
                                                    .subscribe(null, error -> log.error("Ошибка при сохранении (doFinally) RAG-ответа", error));
                                        });
                            });
                });
    }

    private Mono<List<Message>> getHistoryForLlm(UUID sessionId) {
        return chatHistoryService.getLastNMessages(sessionId, 10);
    }

    /**
     * Извлекает чистый текст ответа из JSON, если LLM вернула структурированный ответ.
     */
    private String extractFinalAnswer(String rawText) {
        if (rawText == null || rawText.isBlank()) return "";
        // Эвристика: если не начинается с фигурной скобки, считаем обычным текстом
        if (!rawText.trim().startsWith("{")) return rawText;

        try {
            String jsonBlock = jsonExtractorUtil.extractJsonBlock(rawText);
            if (jsonBlock.isEmpty()) return rawText;

            JsonNode rootNode = objectMapper.readTree(jsonBlock);
            if (rootNode.has("finalAnswer")) {
                return rootNode.get("finalAnswer").asText();
            }
        } catch (Exception e) {
            log.warn("Не удалось извлечь finalAnswer из ответа при сохранении истории. Сохраняется сырой текст.", e);
        }
        return rawText;
    }
}
