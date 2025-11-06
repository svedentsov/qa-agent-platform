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
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Сервис, реализующий логику "Router Agent".
 * <p>
 * В этой версии внедрен "быстрый путь" (fast path) с использованием эвристик
 * для мгновенной классификации простых запросов, что кардинально повышает
 * производительность и снижает нагрузку на LLM.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RouterAgentService {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    private static final Set<String> GREETINGS = Set.of("привет", "здравствуй", "hello", "hi", "hey", "добрый день", "доброе утро", "добрый вечер");
    private static final Pattern RAG_QUERY_PATTERN = Pattern.compile("^(что|где|когда|кто|как|почему|сколько|какой|whose|what|where|when|who|how|why|расскажи|опиши|explain|describe|tell me about)\\b.*|.*\\?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE_GEN_PATTERN = Pattern.compile(".*\\b(код|code|пример|example|sample|java|python|javascript|selenide|RestAssured|Playwright|сгенерируй|напиши функцию)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern BUG_ANALYSIS_PATTERN = Pattern.compile(".*\\b(баг|ошибка|не работает|сломалось|bug|error|issue|problem|defect)\\b.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern CHITCHAT_PATTERN = Pattern.compile("^(как дела|что нового|спасибо|пожалуйста|thank you|thanks)\\b.*", Pattern.CASE_INSENSITIVE);

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record IntentResponse(String intent) {
    }

    /**
     * Асинхронно определяет намерение пользователя на основе универсального запроса.
     * Сначала использует быстрые эвристики, затем, при необходимости, LLM.
     *
     * @param request Универсальный запрос пользователя.
     * @return {@link Mono}, который по завершении будет содержать определенный {@link QueryIntent}.
     */
    public Mono<QueryIntent> route(UniversalRequest request) {
        String query = request.query();
        String context = request.context();

        // --- ЭТАП 1: Быстрый путь через эвристики ---
        Optional<QueryIntent> heuristicIntent = routeWithHeuristics(query, context);
        if (heuristicIntent.isPresent()) {
            log.info("Быстрая маршрутизация: запрос '{}' классифицирован эвристически как {}.", query, heuristicIntent.get());
            return Mono.just(heuristicIntent.get());
        }

        // --- ЭТАП 2: Fallback на LLM для сложных случаев ---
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
     * Выполняет быструю классификацию на основе регулярных выражений и ключевых слов.
     *
     * @param query   Запрос пользователя.
     * @param context Дополнительный контекст.
     * @return {@link Optional} с определенным намерением или пустой, если требуется LLM.
     */
    private Optional<QueryIntent> routeWithHeuristics(String query, String context) {
        if (query == null || query.isBlank()) {
            return (context != null && !context.isBlank()) ? Optional.of(QueryIntent.SUMMARIZATION) : Optional.of(QueryIntent.CHITCHAT);
        }

        String trimmedQuery = query.trim().toLowerCase();

        if (GREETINGS.contains(trimmedQuery)) {
            return Optional.of(QueryIntent.CHITCHAT);
        }
        if (CHITCHAT_PATTERN.matcher(trimmedQuery).matches()) {
            return Optional.of(QueryIntent.CHITCHAT);
        }
        if (BUG_ANALYSIS_PATTERN.matcher(trimmedQuery).matches()) {
            return Optional.of(QueryIntent.BUG_ANALYSIS);
        }
        if (CODE_GEN_PATTERN.matcher(trimmedQuery).matches()) {
            return Optional.of(QueryIntent.CODE_GENERATION);
        }
        if (RAG_QUERY_PATTERN.matcher(trimmedQuery).matches()) {
            return Optional.of(QueryIntent.RAG_QUERY);
        }
        return Optional.empty();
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
