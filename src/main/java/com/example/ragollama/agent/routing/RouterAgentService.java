package com.example.ragollama.agent.routing;

import com.example.ragollama.orchestration.dto.UniversalRequest;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class RouterAgentService {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    private static final Set<String> GREETINGS = Set.of(
            "привет", "здравствуй", "hello", "hi", "hey",
            "добрый день", "как дела", "how are you", "спасибо"
    );

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record IntentResponse(String intent) {
    }

    public Mono<QueryIntent> route(UniversalRequest request) {
        String query = request.query();
        if (query == null || query.isBlank()) {
            return Mono.just(QueryIntent.CHITCHAT);
        }
        String trimmedQuery = query.trim().toLowerCase();
        if (trimmedQuery.startsWith("/")) {
            return Mono.just(QueryIntent.DIRECT_INVOCATION);
        }
        if (trimmedQuery.contains("@")) {
            log.debug("Mention '@' detected in query. Bias towards RAG_QUERY.");
            return Mono.just(QueryIntent.RAG_QUERY);
        }
        if (GREETINGS.contains(trimmedQuery)) {
            return Mono.just(QueryIntent.CHITCHAT);
        }
        return promptService.renderAsync("routerAgentPrompt", Map.of("query", query))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FAST_RELIABLE, true))
                .map(tuple -> parseIntent(tuple.getT1()))
                .onErrorResume(e -> Mono.just(QueryIntent.UNKNOWN));
    }

    private QueryIntent parseIntent(String json) {
        try {
            String cleaned = jsonExtractorUtil.extractJsonBlock(json);
            if (cleaned.isEmpty()) return QueryIntent.UNKNOWN;
            IntentResponse response = objectMapper.readValue(cleaned, IntentResponse.class);
            return QueryIntent.valueOf(response.intent().toUpperCase().replace(" ", "_"));
        } catch (Exception e) {
            return QueryIntent.UNKNOWN;
        }
    }
}
