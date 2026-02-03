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

    private static final Set<String> FAST_PATH_CHITCHAT = Set.of(
            "привет", "здравствуй", "hello", "hi", "hey",
            "добрый день", "доброе утро", "добрый вечер",
            "как дела", "как у тебя дела", "how are you",
            "спасибо", "благодарю", "thank you", "thanks",
            "пожалуйста", "you're welcome"
    );

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record IntentResponse(String intent) {
    }

    public Mono<QueryIntent> route(UniversalRequest request) {
        String query = request.query();
        if (query == null || query.isBlank()) {
            return Mono.just(QueryIntent.CHITCHAT);
        }

        // 1. Приоритетная проверка на прямой вызов агента через @
        if (query.trim().startsWith("@")) {
            log.info("Маршрутизация: обнаружен прямой вызов агента в запросе '{}'", query);
            return Mono.just(QueryIntent.DIRECT_INVOCATION);
        }

        // 2. Эвристики для чата
        if (FAST_PATH_CHITCHAT.contains(query.trim().toLowerCase())) {
            log.info("Быстрая маршрутизация: запрос '{}' классифицирован как CHITCHAT.", query);
            return Mono.just(QueryIntent.CHITCHAT);
        }

        // 3. LLM маршрутизация
        log.info("Эвристики не дали однозначного ответа. Запуск LLM-маршрутизатора для запроса: '{}'", query);
        return promptService.renderAsync("routerAgentPrompt", Map.of("query", query))
                .flatMap(promptString -> {
                    Prompt prompt = new Prompt(promptString);
                    return llmClient.callChat(prompt, ModelCapability.FAST_RELIABLE, true);
                })
                .map(tuple -> parseIntentFromLlmResponse(tuple.getT1()))
                .doOnSuccess(intent -> log.info("LLM-маршрутизация: запрос '{}' классифицирован как: {}", query, intent))
                .onErrorResume(e -> {
                    log.warn("Ошибка при LLM-маршрутизации запроса '{}'. Используется UNKNOWN.", query, e);
                    return Mono.just(QueryIntent.UNKNOWN);
                });
    }

    private QueryIntent parseIntentFromLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("LLM-маршрутизатор вернул пустой JSON. Ответ: {}", jsonResponse);
                return QueryIntent.UNKNOWN;
            }
            IntentResponse response = objectMapper.readValue(cleanedJson, IntentResponse.class);
            if (response.intent == null || response.intent.isBlank()) {
                return QueryIntent.UNKNOWN;
            }
            try {
                return QueryIntent.valueOf(response.intent().toUpperCase().replace(" ", "_"));
            } catch (IllegalArgumentException e) {
                log.warn("LLM-маршрутизатор вернул невалидное значение intent: '{}'. Полный ответ: {}", response.intent(), jsonResponse);
                return QueryIntent.UNKNOWN;
            }
        } catch (JsonProcessingException e) {
            log.error("LLM-маршрутизатор вернул невалидный JSON: {}", jsonResponse, e);
            throw new LlmJsonResponseParseException("LLM-маршрутизатор вернул невалидный JSON.", e, jsonResponse);
        }
    }
}
