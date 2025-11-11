package com.example.ragollama.orchestration;

import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.rag.api.dto.RagQueryRequest;
import com.example.ragollama.rag.api.dto.RagQueryResponse;
import com.example.ragollama.rag.api.dto.StreamingResponsePart;
import com.example.ragollama.rag.pipeline.steps.RagPipelineOrchestrator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.UUID;

/**
 * Сервис-фасад для RAG, адаптированный для реактивного стека.
 * <p>
 * Является мостом между универсальным оркестратором и специализированным
 * RAG-конвейером. Отвечает за управление диалогом в контексте RAG-запроса.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RagApplicationService {

    private final RagPipelineOrchestrator ragPipelineOrchestrator;
    private final DialogManager dialogManager;

    /**
     * Асинхронно обрабатывает RAG-запрос в режиме "запрос-ответ".
     *
     * @param request DTO с запросом от пользователя.
     * @param taskId  ID асинхронной задачи, связанной с этим запросом.
     * @return {@link Mono} с полным, обогащенным ответом от RAG-системы.
     */
    public Mono<RagQueryResponse> processRagRequestAsync(RagQueryRequest request, UUID taskId) {
        return dialogManager.startTurn(request.sessionId(), request.query(), MessageRole.USER)
                .flatMap(turnContext ->
                        ragPipelineOrchestrator.queryAsync(
                                        request.query(),
                                        turnContext.history(),
                                        request.topK(),
                                        request.similarityThreshold(),
                                        turnContext.sessionId(),
                                        taskId
                                )
                                .flatMap(ragAnswer ->
                                        dialogManager.endTurn(turnContext.sessionId(), turnContext.userMessageId(), ragAnswer.answer(), MessageRole.ASSISTANT, taskId, ragAnswer.finalPrompt())
                                                .thenReturn(new RagQueryResponse(
                                                        ragAnswer.answer(),
                                                        ragAnswer.sourceCitations(),
                                                        turnContext.sessionId(),
                                                        ragAnswer.queryFormationHistory(),
                                                        ragAnswer.finalPrompt(),
                                                        ragAnswer.trustScoreReport(),
                                                        ragAnswer.validationReport()
                                                ))
                                )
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
        return dialogManager.startTurn(request.sessionId(), request.query(), MessageRole.USER)
                .flatMapMany(turnContext -> {
                    final StringBuilder fullResponseBuilder = new StringBuilder();

                    return ragPipelineOrchestrator.queryStream(
                                    request.query(),
                                    turnContext.history(),
                                    request.topK(),
                                    request.similarityThreshold(),
                                    turnContext.sessionId(),
                                    taskId
                            )
                            .doOnNext(part -> {
                                if (part instanceof StreamingResponsePart.Content content) {
                                    fullResponseBuilder.append(content.text());
                                }
                            })
                            // Этот блок гарантированно выполнится при любом завершении потока (complete, error, cancel)
                            .doFinally(signalType -> {
                                if (signalType == SignalType.CANCEL) {
                                    log.warn("Поток для задачи {} был отменен клиентом. Сохраняется частичный результат.", taskId);
                                }
                                String fullResponse = fullResponseBuilder.toString();
                                if (!fullResponse.isBlank()) {
                                    // finalPrompt будет записан в аудит лог на более низком уровне
                                    dialogManager.endTurn(turnContext.sessionId(), turnContext.userMessageId(), fullResponse, MessageRole.ASSISTANT, taskId, null)
                                            .subscribe(null, error -> log.error("Ошибка при сохранении (doFinally) RAG-ответа", error));
                                }
                            });
                });
    }
}
