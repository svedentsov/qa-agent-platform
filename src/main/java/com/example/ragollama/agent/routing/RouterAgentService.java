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

/**
 * Сервис, реализующий логику "Router Agent", который определяет намерение
 * пользователя для выбора соответствующего конвейера обработки.
 * <p>
 * Эта версия реализует многоуровневую стратегию маршрутизации:
 * <ol>
 *     <li><b>Fast Path:</b> Сначала выполняется быстрая проверка на вхождение
 *     в список известных разговорных фраз для мгновенного ответа.</li>
 *     <li><b>LLM Fallback:</b> Если запрос не является тривиальным, он передается
 *     LLM для глубокого семантического анализа.</li>
 * </ol>
 * Такой подход обеспечивает высокую производительность для частых запросов и
 * семантическую точность для всех остальных.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RouterAgentService {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * Набор однозначных разговорных фраз для быстрой детерминированной проверки.
     */
    private static final Set<String> FAST_PATH_CHITCHAT = Set.of(
            "привет", "здравствуй", "hello", "hi", "hey",
            "добрый день", "доброе утро", "добрый вечер",
            "как дела", "как у тебя дела", "how are you",
            "спасибо", "благодарю", "thank you", "thanks",
            "пожалуйста", "you're welcome"
    );

    /**
     * Внутренний DTO для парсинга ответа от LLM-классификатора.
     *
     * @param intent Определенное намерение в виде строки.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    private record IntentResponse(String intent) {
    }

    /**
     * Асинхронно определяет намерение пользователя, используя гибридную стратегию.
     *
     * @param request Универсальный запрос пользователя.
     * @return {@link Mono}, который по завершении будет содержать определенный {@link QueryIntent}.
     */
    public Mono<QueryIntent> route(UniversalRequest request) {
        String query = request.query();
        if (query == null || query.isBlank()) {
            return Mono.just(QueryIntent.CHITCHAT);
        }

        // --- Уровень 1: Fast Path ---
        if (FAST_PATH_CHITCHAT.contains(query.trim().toLowerCase())) {
            log.info("Быстрая маршрутизация: запрос '{}' классифицирован как CHITCHAT.", query);
            return Mono.just(QueryIntent.CHITCHAT);
        }

        // --- Уровень 2: LLM Fallback ---
        log.info("Эвристики не дали однозначного ответа. Запуск LLM-маршрутизатора для запроса: '{}'", query);
        String promptString = promptService.render("routerAgentPrompt", Map.of("query", query));
        Prompt prompt = new Prompt(promptString);

        return llmClient.callChat(prompt, ModelCapability.FAST_RELIABLE, true)
                .map(tuple -> parseIntentFromLlmResponse(tuple.getT1()))
                .doOnSuccess(intent -> log.info("LLM-маршрутизация: запрос '{}' классифицирован как: {}", query, intent))
                .onErrorResume(e -> {
                    log.warn("Ошибка при LLM-маршрутизации запроса '{}'. Используется UNKNOWN.", query, e);
                    return Mono.just(QueryIntent.UNKNOWN);
                });
    }

    /**
     * Безопасно парсит JSON-ответ от LLM-классификатора.
     *
     * @param jsonResponse Сырой JSON-ответ от языковой модели.
     * @return Определенное намерение {@link QueryIntent} или {@code QueryIntent.UNKNOWN} в случае ошибки.
     * @throws LlmJsonResponseParseException если парсинг JSON завершился критической ошибкой.
     */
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
