package com.example.ragollama.orchestration;

import com.example.ragollama.chat.api.dto.ChatRequest;
import com.example.ragollama.chat.api.dto.ChatResponse;
import com.example.ragollama.chat.domain.ChatService;
import com.example.ragollama.chat.domain.model.MessageRole;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.Collections;
import java.util.UUID;

/**
 * Сервис-фасад для чата, адаптированный для работы с реактивным DialogManager.
 * <p>
 * Отвечает за координацию между управлением диалогом и непосредственным
 * вызовом языковой модели для генерации ответов в режиме чата.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChatApplicationService {

    private final ChatService chatService;
    private final DialogManager dialogManager;

    /**
     * Асинхронно обрабатывает запрос в чат и возвращает полный ответ.
     *
     * @param request DTO с запросом от пользователя.
     * @param taskId  ID асинхронной задачи, связанной с этим запросом.
     * @return {@link Mono} с полным ответом от чата.
     */
    public Mono<ChatResponse> processChatRequestAsync(ChatRequest request, UUID taskId) {
        return dialogManager.startTurn(request.sessionId(), request.message(), MessageRole.USER)
                .flatMap(turnContext ->
                        chatService.processChatRequestAsync(turnContext.history())
                                .flatMap(tuple -> {
                                    String llmAnswer = tuple.getT1();
                                    String finalPrompt = tuple.getT2().getContents();
                                    return dialogManager.endTurn(turnContext.sessionId(), turnContext.userMessageId(), llmAnswer, MessageRole.ASSISTANT, taskId, finalPrompt)
                                            .thenReturn(new ChatResponse(llmAnswer, turnContext.sessionId(), finalPrompt));
                                })
                );
    }

    /**
     * Обрабатывает запрос в чат в потоковом режиме с гарантированным сохранением
     * и корректной обработкой отмены.
     *
     * @param request DTO с запросом от пользователя.
     * @param taskId  ID асинхронной задачи.
     * @return {@link Flux} со структурированными частями ответа.
     */
    public Flux<UniversalResponse> processChatRequestStream(ChatRequest request, UUID taskId) {
        return dialogManager.startTurn(request.sessionId(), request.message(), MessageRole.USER)
                .flatMapMany(turnContext -> {
                    final StringBuilder fullResponseBuilder = new StringBuilder();
                    final Prompt prompt = new Prompt(turnContext.history());

                    return chatService.processChatRequestStream(prompt)
                            .doOnNext(fullResponseBuilder::append)
                            .map(text -> (UniversalResponse) new UniversalResponse.Content(text))
                            // Этот блок гарантированно выполнится при любом завершении потока
                            .doFinally(signalType -> {
                                if (signalType == SignalType.CANCEL) {
                                    log.warn("Поток чата для задачи {} был отменен клиентом. Сохраняется частичный результат.", taskId);
                                }
                                String fullResponse = fullResponseBuilder.toString();
                                if (!fullResponse.isBlank()) {
                                    dialogManager.endTurn(turnContext.sessionId(), turnContext.userMessageId(), fullResponse, MessageRole.ASSISTANT, taskId, prompt.getContents())
                                            .subscribe(null, error -> log.error("Ошибка при сохранении (doFinally) Chat-ответа", error));
                                }
                            });
                });
    }
}
