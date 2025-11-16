package com.example.ragollama.orchestration;

import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.rag.api.dto.RagQueryRequest;
import com.example.ragollama.rag.api.dto.RagQueryResponse;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.pipeline.steps.RagPipelineOrchestrator;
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
 * Является мостом между универсальным оркестратором и специализированным
 * RAG-конвейером. Отвечает за управление диалогом в контексте RAG-запроса,
 * включая корректную сборку истории сообщений.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RagApplicationService {

    private final RagPipelineOrchestrator ragPipelineOrchestrator;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;

    /**
     * Асинхронно обрабатывает RAG-запрос в режиме "запрос-ответ".
     *
     * @param request DTO с запросом от пользователя.
     * @param taskId  ID асинхронной задачи, связанной с этим запросом.
     * @return {@link Mono} с полным, обогащенным ответом от RAG-системы.
     */
    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session ->
                        // 1. СНАЧАЛА загружаем историю
                        getHistoryForLlm(session.getSessionId())
                                .flatMap(history -> {
                                    // 2. ДОБАВЛЯЕМ текущее сообщение в память
                                    List<Message> messagesForLlm = new ArrayList<>(history);
                                    messagesForLlm.add(new UserMessage(request.query()));

                                    // 3. Вызываем RAG-конвейер с корректной историей
                                    return ragPipelineOrchestrator.queryAsync(
                                                    request.query(),
                                                    messagesForLlm,
                                                    request.topK(),
                                                    request.similarityThreshold(),
                                                    session.getSessionId(),
                                                    taskId
                                            )
                                            .flatMap(ragAnswer ->
                                                    // 4. ПОСЛЕ ответа, сохраняем оба сообщения
                                                    dialogManager.saveTurn(session, request.query(), ragAnswer.answer(), taskId, ragAnswer.finalPrompt())
                                                            .thenReturn(new RagQueryResponse(
                                                                    ragAnswer.answer(),
                                                                    ragAnswer.sourceCitations(),
                                                                    session.getSessionId(),
                                                                    ragAnswer.queryFormationHistory(),
                                                                    ragAnswer.finalPrompt(),
                                                                    ragAnswer.trustScoreReport(),
                                                                    ragAnswer.validationReport()
                                                            ))
                                            );
                                })
                );
    }

    /**
     * Обрабатывает RAG-запрос в потоковом режиме (Server-Sent Events) с корректной
     * обработкой отмены и персистентностью частичных результатов.
     *
     * @param request DTO с запросом от пользователя.
     * @param taskId  ID асинхронной задачи.
     * @return {@link Flux} со структурированными частями ответа.
     */
    public Flux<StreamingResponsePart> processRagRequestStream(RagQueryRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> {
                    final StringBuilder fullResponseBuilder = new StringBuilder();

                    // 1. СНАЧАЛА загружаем историю
                    return getHistoryForLlm(session.getSessionId())
                            .flatMapMany(history -> {
                                // 2. ДОБАВЛЯЕМ текущее сообщение в память
                                List<Message> messagesForLlm = new ArrayList<>(history);
                                messagesForLlm.add(new UserMessage(request.query()));

                                // 3. Вызываем RAG-конвейер с корректной историей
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
                                        // 4. ПОСЛЕ завершения потока, сохраняем оба сообщения
                                        .doFinally(signalType -> {
                                            if (signalType == SignalType.CANCEL) {
                                                log.warn("Поток для задачи {} был отменен клиентом. Сохраняется частичный результат.", taskId);
                                            }
                                            String fullResponse = fullResponseBuilder.toString();
                                            // finalPrompt будет записан в аудит лог на более низком уровне
                                            dialogManager.saveTurn(session, request.query(), fullResponse, taskId, null)
                                                    .subscribe(null, error -> log.error("Ошибка при сохранении (doFinally) RAG-ответа", error));
                                        });
                            });
                });
    }

    /**
     * Получает историю сообщений для передачи в LLM.
     *
     * @param sessionId ID сессии.
     * @return {@link Mono} со списком сообщений.
     */
    private Mono<List<Message>> getHistoryForLlm(UUID sessionId) {
        // TODO: Вынести 10 в конфигурацию
        return chatHistoryService.getLastNMessages(sessionId, 10);
    }
}
