package com.svedentsov.qa.orchestration.handlers;

import com.svedentsov.qa.agent.routing.QueryIntent;
import com.svedentsov.qa.orchestration.ChatIntentHandler;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.dto.UniversalResponse;
import com.svedentsov.qa.orchestration.dto.UniversalSyncResponse;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;

/**
 * Описывает вложенный компонент Conversation Continuity Handler, используемый в контуре маршрутизации намерений.
 */
@Component
@Order(1)
@Slf4j
@RequiredArgsConstructor
public class ConversationContinuityHandler implements IntentHandler {

    private final ChatIntentHandler chatIntentHandler;
    private final LlmClient llmClient;
    private final PromptService promptService;


    @Override
    public QueryIntent canHandle() {
        return QueryIntent.CHITCHAT;
    }

    public Mono<Boolean> isConversational(UniversalRequest request) {
        if (request.history() == null || request.history().isEmpty() || request.query() == null || request.query().isBlank()) {
            return Mono.just(false);
        }

        var lastMessage = request.history().get(request.history().size() - 1);
        if (!"ASSISTANT".equalsIgnoreCase(lastMessage.type())) {
            return Mono.just(false);
        }
        return promptService.renderAsync("continuityCheckPrompt", Map.of(
                        "lastAssistantMessage", lastMessage.content(),
                        "userQuery", request.query()
                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST, false))
                .map(tuple -> "true".equalsIgnoreCase(tuple.getT1().trim()))
                .doOnSuccess(isConv -> {
                    if (isConv) {
                        log.info("Обработчик непрерывности диалога: ИИ-классификатор перехватил запрос '{}' как продолжение диалога.", request.query());
                    }
                })
                .onErrorReturn(false);
    }

    @Override
    public Mono<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return chatIntentHandler.handleSync(request, taskId);
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return chatIntentHandler.handleStream(request, taskId);
    }
}
