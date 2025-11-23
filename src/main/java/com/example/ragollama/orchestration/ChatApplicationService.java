package com.example.ragollama.orchestration;

import com.example.ragollama.chat.api.dto.ChatRequest;
import com.example.ragollama.chat.api.dto.ChatResponse;
import com.example.ragollama.chat.domain.ChatHistoryFormatter;
import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Сервис-фасад для чата, адаптированный для работы с реактивным DialogManager.
 * <p>
 * Отвечает за координацию между управлением диалогом и непосредственным
 * вызовом языковой модели для генерации ответов в режиме чата. В этой версии
 * сервис делегирует всю сложную логику форматирования истории специализированному
 * компоненту {@link ChatHistoryFormatter}.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChatApplicationService {

    private final com.example.ragollama.chat.domain.ChatService chatService;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;
    private final ChatHistoryFormatter chatHistoryFormatter;

    /**
     * Асинхронно обрабатывает запрос в чат и возвращает полный ответ.
     *
     * @param request DTO с запросом от пользователя.
     * @param taskId  ID асинхронной задачи, связанной с этим запросом.
     * @return {@link Mono} с полным ответом от чата.
     */
    public Mono<ChatResponse> processChatRequestAsync(ChatRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session ->
                        chatHistoryService.getFullLastNMessages(session.getSessionId(), 10)
                                .flatMap(fullHistory -> {
                                    List<Message> messagesForLlm = new ArrayList<>();
                                    messagesForLlm.add(new SystemMessage(chatHistoryFormatter.format(fullHistory)));
                                    messagesForLlm.add(new UserMessage(request.message()));

                                    return chatService.processChatRequestAsync(messagesForLlm)
                                            .flatMap(tuple -> {
                                                String llmAnswer = tuple.getT1();
                                                String finalPrompt = tuple.getT2().getContents();
                                                return dialogManager.saveTurn(session, request.message(), llmAnswer, taskId, finalPrompt)
                                                        .thenReturn(new ChatResponse(llmAnswer, session.getSessionId(), finalPrompt));
                                            });
                                })
                );
    }

    /**
     * Обрабатывает запрос в чат в потоковом режиме с гарантированным сохранением
     * и корректной обработкой отмены.
     * <p>
     * Теперь отправляет событие с метаданными (промптом) клиенту перед завершением.
     *
     * @param request DTO с запросом от пользователя.
     * @param taskId  ID асинхронной задачи.
     * @return {@link Flux} со структурированными частями ответа.
     */
    public Flux<UniversalResponse> processChatRequestStream(ChatRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMapMany(session -> {
                    final StringBuilder fullResponseBuilder = new StringBuilder();
                    return chatHistoryService.getFullLastNMessages(session.getSessionId(), 10)
                            .flatMapMany(fullHistory -> {
                                List<Message> messagesForLlm = new ArrayList<>();
                                messagesForLlm.add(new SystemMessage(chatHistoryFormatter.format(fullHistory)));
                                messagesForLlm.add(new UserMessage(request.message()));

                                // Явно создаем Prompt, чтобы получить доступ к его содержимому
                                final Prompt prompt = new Prompt(messagesForLlm);
                                final String finalPromptContent = prompt.getContents();

                                return chatService.processChatRequestStream(prompt)
                                        .doOnNext(fullResponseBuilder::append)
                                        .map(UniversalResponse.Content::new)
                                        .cast(UniversalResponse.class) // Приведение типа для concatWith
                                        // Отправляем метаданные с промптом клиенту (пустые списки для источников и истории)
                                        .concatWith(Mono.just(new UniversalResponse.Sources(
                                                List.of(),
                                                List.of(),
                                                finalPromptContent
                                        )))
                                        .doFinally(signalType -> {
                                            if (signalType == SignalType.CANCEL) {
                                                log.warn("Поток чата для задачи {} был отменен клиентом. Сохраняется частичный результат.", taskId);
                                            }
                                            String fullResponse = fullResponseBuilder.toString();
                                            if (!fullResponse.isBlank()) {
                                                dialogManager.saveTurn(session, request.message(), fullResponse, taskId, finalPromptContent)
                                                        .subscribe(null, error -> log.error("Ошибка при сохранении (doFinally) Chat-ответа", error));
                                            }
                                        });
                            });
                });
    }
}
