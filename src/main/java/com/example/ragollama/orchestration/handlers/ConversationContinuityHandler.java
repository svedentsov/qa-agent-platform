package com.example.ragollama.orchestration.handlers;

import com.example.ragollama.agent.routing.QueryIntent;
import com.example.ragollama.orchestration.ChatIntentHandler;
import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.orchestration.dto.UniversalResponse;
import com.example.ragollama.orchestration.dto.UniversalSyncResponse;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Приоритетный обработчик, который с помощью LLM проверяет, является ли запрос продолжением диалога.
 */
@Component
@Order(1) // Наивысший приоритет
@Slf4j
@RequiredArgsConstructor
public class ConversationContinuityHandler implements IntentHandler {

    private final ChatIntentHandler chatIntentHandler;
    private final LlmClient llmClient;
    private final PromptService promptService;


    @Override
    public QueryIntent canHandle() {
        // Этот обработчик теперь имеет свой интент, но он используется только для карты в UniversalFacade
        return QueryIntent.CHITCHAT;
    }

    /**
     * Асинхронно проверяет, является ли запрос продолжением диалога с помощью LLM.
     * @param request Универсальный запрос.
     * @return Mono<Boolean> true, если это короткий разговорный ответ.
     */
    public Mono<Boolean> isConversational(UniversalRequest request) {
        if (request.history() == null || request.history().isEmpty() || request.query() == null || request.query().isBlank()) {
            return Mono.just(false);
        }

        var lastMessage = request.history().get(request.history().size() - 1);
        if (!"ASSISTANT".equalsIgnoreCase(lastMessage.type())) {
            return Mono.just(false);
        }

        String promptString = promptService.render("continuityCheckPrompt", Map.of(
                "lastAssistantMessage", lastMessage.content(),
                "userQuery", request.query()
        ));

        return llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST, false)
                .map(tuple -> "true".equalsIgnoreCase(tuple.getT1().trim()))
                .doOnSuccess(isConv -> {
                    if (isConv) {
                        log.info("ConversationContinuityHandler: AI-классификатор перехватил запрос '{}' как продолжение диалога.", request.query());
                    }
                })
                .onErrorReturn(false);
    }

    @Override
    public CompletableFuture<UniversalSyncResponse> handleSync(UniversalRequest request, UUID taskId) {
        return chatIntentHandler.handleSync(request, taskId);
    }

    @Override
    public Flux<UniversalResponse> handleStream(UniversalRequest request, UUID taskId) {
        return chatIntentHandler.handleStream(request, taskId);
    }
}
