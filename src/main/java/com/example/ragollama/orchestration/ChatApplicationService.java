package com.example.ragollama.orchestration;

import com.example.ragollama.chat.api.dto.ChatRequest;
import com.example.ragollama.chat.api.dto.ChatResponse;
import com.example.ragollama.chat.domain.ChatHistoryFormatter;
import com.example.ragollama.chat.domain.ChatHistoryService;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.shared.llm.LlmRouterService;
import com.example.ragollama.shared.llm.ModelCapability;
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
import java.util.concurrent.atomic.AtomicReference;

/**
 * Сервис-фасад для чата, адаптированный для работы с реактивным DialogManager.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChatApplicationService {

    private final com.example.ragollama.chat.domain.ChatService chatService;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;
    private final ChatHistoryFormatter chatHistoryFormatter;
    private final LlmRouterService llmRouterService;

    /**
     * Асинхронно обрабатывает запрос в чат и возвращает полный ответ.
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
                                                return dialogManager.saveTurn(
                                                                session,
                                                                request.message(),
                                                                llmAnswer,
                                                                taskId,
                                                                finalPrompt,
                                                                request.parentMessageId()
                                                        )
                                                        .thenReturn(new ChatResponse(llmAnswer, session.getSessionId(), finalPrompt));
                                            });
                                })
                );
    }

    /**
     * Обрабатывает запрос в чат в потоковом режиме.
     */
    public Flux<UniversalResponse> processChatRequestStream(ChatRequest request, UUID taskId) {
        long startTime = System.currentTimeMillis();
        return llmRouterService.getModelFor(ModelCapability.BALANCED)
                .flatMapMany(resolvedModelName -> {
                    return dialogManager.findOrCreateSession(request.sessionId())
                            .flatMapMany(session -> {
                                final StringBuilder fullResponseBuilder = new StringBuilder();
                                final AtomicReference<org.springframework.ai.chat.metadata.Usage> usageRef = new AtomicReference<>();
                                final AtomicReference<String> modelNameRef = new AtomicReference<>(resolvedModelName);

                                return chatHistoryService.getFullLastNMessages(session.getSessionId(), 10)
                                        .flatMapMany(fullHistory -> {
                                            List<Message> messagesForLlm = new ArrayList<>();
                                            messagesForLlm.add(new SystemMessage(chatHistoryFormatter.format(fullHistory)));
                                            messagesForLlm.add(new UserMessage(request.message()));
                                            Prompt prompt = new Prompt(messagesForLlm);
                                            String finalPromptContent = prompt.getContents();

                                            return chatService.processChatRequestStreamFullResponse(prompt)
                                                    .flatMap(chatResponse -> {
                                                        if (chatResponse.getMetadata() != null && chatResponse.getMetadata().getUsage() != null) {
                                                            usageRef.set(chatResponse.getMetadata().getUsage());
                                                        }
                                                        if (chatResponse.getResult() != null && chatResponse.getResult().getOutput() != null) {
                                                            String content = chatResponse.getResult().getOutput().getText();
                                                            if (content != null) {
                                                                fullResponseBuilder.append(content);
                                                                return Flux.just((UniversalResponse) new UniversalResponse.Content(content));
                                                            }
                                                        }
                                                        return Flux.empty();
                                                    })
                                                    .concatWith(Mono.defer(() -> {
                                                        long durationMs = System.currentTimeMillis() - startTime;
                                                        int tokens = usageRef.get() != null ? usageRef.get().getTotalTokens().intValue() : fullResponseBuilder.length() / 3;
                                                        double tps = durationMs > 0 ? (double) tokens / (durationMs / 1000.0) : 0.0;
                                                        return Mono.just(new UniversalResponse.Statistics(
                                                                modelNameRef.get(),
                                                                tokens,
                                                                durationMs,
                                                                tps
                                                        ));
                                                    }))
                                                    .concatWith(Mono.just(new UniversalResponse.Sources(
                                                            List.of(), List.of(), finalPromptContent
                                                    )))
                                                    .doFinally(signalType -> {
                                                        long durationMs = System.currentTimeMillis() - startTime;
                                                        int tokens = usageRef.get() != null ? usageRef.get().getTotalTokens().intValue() : 0;

                                                        if (signalType == SignalType.CANCEL) {
                                                            log.warn("Поток чата для задачи {} был отменен клиентом.", taskId);
                                                        }
                                                        String fullResponse = fullResponseBuilder.toString();
                                                        if (!fullResponse.isBlank()) {
                                                            dialogManager.saveTurnWithMetrics(
                                                                    session,
                                                                    request.message(),
                                                                    fullResponse,
                                                                    taskId,
                                                                    finalPromptContent,
                                                                    modelNameRef.get(),
                                                                    tokens,
                                                                    durationMs,
                                                                    request.parentMessageId()
                                                            ).subscribe(null, error -> log.error("Ошибка при сохранении Chat-ответа", error));
                                                        }
                                                    });
                                        });
                            });
                });
    }
}
