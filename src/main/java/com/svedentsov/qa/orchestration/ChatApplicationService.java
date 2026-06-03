package com.svedentsov.qa.orchestration;

import com.svedentsov.qa.chat.api.dto.ChatRequest;
import com.svedentsov.qa.chat.api.dto.ChatResponse;
import com.svedentsov.qa.chat.domain.ChatHistoryFormatter;
import com.svedentsov.qa.chat.domain.ChatHistoryService;
import com.svedentsov.qa.chat.domain.ChatService;
import com.svedentsov.qa.chat.domain.model.ChatMessage;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.shared.llm.LlmRouterService;
import com.svedentsov.qa.shared.llm.ModelCapability;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

@Service
@Slf4j
@RequiredArgsConstructor
public class ChatApplicationService {

    private final ChatService chatService;
    private final DialogManager dialogManager;
    private final ChatHistoryService chatHistoryService;
    private final ChatHistoryFormatter chatHistoryFormatter;
    private final LlmRouterService llmRouterService;

    public Mono<ChatResponse> processChatRequestAsync(ChatRequest request, UUID taskId) {
        return dialogManager.findOrCreateSession(request.sessionId())
                .flatMap(session ->
                        chatHistoryService.getFullLastNMessages(session.getSessionId(), 20)
                                .flatMap(fullHistory -> {
                                    List<ChatMessage> filteredHistory = filterHistoryByParent(fullHistory, request.parentMessageId());
                                    List<Message> messagesForLlm = new ArrayList<>();
                                    String formattedHistory = chatHistoryFormatter.format(filteredHistory);
                                    messagesForLlm.add(new SystemMessage(formattedHistory + "\n\n"));
                                    String formattedUserMessage = chatHistoryFormatter.formatEntry("USER", request.message(), OffsetDateTime.now());
                                    messagesForLlm.add(new UserMessage(formattedUserMessage));
                                    return chatService.processChatRequestAsync(messagesForLlm, request.modelName())
                                            .flatMap(tuple -> {
                                                String llmAnswer = tuple.getT1();
                                                String finalPrompt = tuple.getT2().getContents();
                                                return dialogManager.saveTurn(
                                                                session, request.message(), llmAnswer, taskId,
                                                                finalPrompt, request.parentMessageId(), List.of(), List.of(), request.promptUsages()
                                                        )
                                                        .thenReturn(new ChatResponse(llmAnswer, session.getSessionId(), finalPrompt));
                                            });
                                })
                );
    }

    public Flux<UniversalResponse> processChatRequestStream(ChatRequest request, UUID taskId) {
        long startTime = System.currentTimeMillis();
        return llmRouterService.getModelFor(ModelCapability.BALANCED, request.modelName())
                .flatMapMany(resolvedModelName -> dialogManager.findOrCreateSession(request.sessionId())
                        .flatMapMany(session -> {
                            final StringBuilder fullResponseBuilder = new StringBuilder();
                            final AtomicReference<org.springframework.ai.chat.metadata.Usage> usageRef = new AtomicReference<>();
                            final AtomicReference<String> modelNameRef = new AtomicReference<>(resolvedModelName);
                            return chatHistoryService.getFullLastNMessages(session.getSessionId(), 20)
                                    .flatMapMany(fullHistory -> {
                                        List<ChatMessage> filteredHistory = filterHistoryByParent(fullHistory, request.parentMessageId());
                                        List<Message> messagesForLlm = new ArrayList<>();
                                        String formattedHistory = chatHistoryFormatter.format(filteredHistory);
                                        messagesForLlm.add(new SystemMessage(formattedHistory + "\n\n"));
                                        String formattedUserMessage = chatHistoryFormatter.formatEntry("USER", request.message(), OffsetDateTime.now());
                                        messagesForLlm.add(new UserMessage(formattedUserMessage));
                                        Prompt prompt = new Prompt(messagesForLlm);
                                        String finalPromptContent = prompt.getContents();
                                        return chatService.processChatRequestStreamFullResponse(prompt, resolvedModelName)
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
                                                    return Mono.just(new UniversalResponse.Statistics(modelNameRef.get(), tokens, durationMs, tps));
                                                }))
                                                .concatWith(Mono.just(new UniversalResponse.Sources(List.of(), List.of(), finalPromptContent)))
                                                .concatWith(Mono.defer(() -> {
                                                    long durationMs = System.currentTimeMillis() - startTime;
                                                    int tokens = usageRef.get() != null ? usageRef.get().getTotalTokens().intValue() : 0;
                                                    String fullResponse = fullResponseBuilder.toString();
                                                    if (fullResponse.isBlank()) {
                                                        return Mono.just(new UniversalResponse.Done("Ответ завершен без содержимого."));
                                                    }
                                                    return dialogManager.saveTurnWithMetrics(
                                                                    session, request.message(), fullResponse, taskId, finalPromptContent,
                                                                    modelNameRef.get(), tokens, durationMs, request.parentMessageId(), List.of(), List.of(), request.promptUsages()
                                                            )
                                                            .thenReturn(new UniversalResponse.Done("Ответ сохранен."));
                                                }));
                                    });
                        }));
    }

    private List<ChatMessage> filterHistoryByParent(List<ChatMessage> fullHistory, UUID parentMessageId) {
        if (parentMessageId == null) {
            return fullHistory;
        }
        int parentIndex = -1;
        for (int i = 0; i < fullHistory.size(); i++) {
            if (fullHistory.get(i).getId().equals(parentMessageId)) {
                parentIndex = i;
                break;
            }
        }
        if (parentIndex != -1) {
            return new ArrayList<>(fullHistory.subList(0, parentIndex + 1));
        }
        log.warn("Родительское сообщение {} не найдено в последних загруженных сообщениях.", parentMessageId);
        return fullHistory;
    }
}
