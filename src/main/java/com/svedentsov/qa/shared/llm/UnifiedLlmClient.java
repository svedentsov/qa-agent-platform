package com.svedentsov.qa.shared.llm;

import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;

import java.util.Map;

/**
 * Унифицированный клиент для LLM вызовов.
 * <p>
 * Объединяет два подхода к работе с LLM:
 * 1. Прямые вызовы через ChatClient (для простых сценариев)
 * 2. Продвинутые вызовы через LlmClient (с маршрутизацией моделей, resilience, трекингом)
 * <p>
 * Предоставляет:
 * - Простые вызовы с промптом как строка
 * - Вызовы с шаблонами промптов
 * - Потоковые вызовы
 * - Вызовы с возможностями модели (capabilities)
 *
 * @see LlmClient
 * @see PromptService
 */
@Slf4j
@Component
public class UnifiedLlmClient {

    private final LlmClient defaultLlmClient;
    private final PromptService promptService;
    private final LlmRouterService llmRouterService;
    private final OpenAiResponsesClient openAiResponsesClient;

    public UnifiedLlmClient(
            LlmClient defaultLlmClient,
            PromptService promptService,
            LlmRouterService llmRouterService,
            OpenAiResponsesClient openAiResponsesClient) {
        this.defaultLlmClient = defaultLlmClient;
        this.promptService = promptService;
        this.llmRouterService = llmRouterService;
        this.openAiResponsesClient = openAiResponsesClient;
    }

    // ==================== Simple String-based Calls ====================

    /**
     * Выполняет простой LLM запрос с промптом как строка.
     * Использует модель по умолчанию (BALANCED).
     *
     * @param prompt промпт для LLM
     * @return ответ LLM как строка
     */
    public Mono<String> call(String prompt) {
        return call(prompt, ModelCapability.BALANCED);
    }

    /**
     * Выполняет LLM запрос с указанной capability.
     *
     * @param prompt     промпт для LLM
     * @param capability требуемая capability модели
     * @return ответ LLM как строка
     */
    public Mono<String> call(String prompt, ModelCapability capability) {
        return defaultLlmClient.callChat(new Prompt(prompt), capability)
                .map(Tuple2::getT1)
                .doOnError(e -> log.error("Вызов LLM завершился ошибкой: {}", e.getMessage()));
    }

    /**
     * Выполняет LLM запрос с ожиданием JSON ответа.
     *
     * @param prompt     промпт для LLM
     * @param capability требуемая capability модели
     * @return ответ LLM как строка (JSON)
     */
    public Mono<String> callForJson(String prompt, ModelCapability capability) {
        return defaultLlmClient.callChat(new Prompt(prompt), capability, true)
                .map(Tuple2::getT1)
                .doOnError(e -> log.error("JSON-вызов LLM завершился ошибкой: {}", e.getMessage()));
    }

    /**
     * Выполняет LLM запрос с обработкой ошибок и резервным значением.
     *
     * @param prompt   промпт для LLM
     * @param fallback значение, возвращаемое при ошибке
     * @return ответ LLM или резервное значение
     */
    public Mono<TokenUsageResponse> callForJsonWithTokenUsage(String prompt, ModelCapability capability) {
        return callForJsonWithTokenUsage(prompt, capability, LlmRequestOptions.ollama(true, false, null))
                .doOnError(e -> log.error("JSON LLM call with token usage failed: {}", e.getMessage()));
    }

    public Mono<TokenUsageResponse> callForJsonWithTokenUsage(
            String prompt,
            ModelCapability capability,
            LlmRequestOptions options) {
        LlmRequestOptions safeOptions = options == null
                ? LlmRequestOptions.ollama(true, false, null)
                : options;
        Mono<TokenUsageResponse> llmResponse = safeOptions.isOpenAi()
                ? callOpenAiWithTokenUsage(prompt, capability, safeOptions)
                : defaultLlmClient.callChatWithTokenUsage(
                                new Prompt(prompt),
                                capability,
                                safeOptions.json(),
                                safeOptions.applySystemPrompt(),
                                safeOptions.maxOutputTokens(),
                                safeOptions.modelName())
                        .map(response -> new TokenUsageResponse(
                                response.text(),
                                response.promptTokens(),
                                response.completionTokens(),
                                null,
                                response.modelName()
                        ));
        return llmResponse.doOnError(e -> log.error("LLM call with token usage through provider {} failed: {}",
                safeOptions.effectiveProvider(), e.getMessage()));
    }

    public Mono<String> callWithFallback(String prompt, String fallback) {
        return call(prompt)
                .onErrorResume(e -> {
                    log.warn("Вызов LLM завершился ошибкой, используется резервное значение: {}", e.getMessage());
                    return Mono.just(fallback);
                });
    }

    // ==================== Template-based Calls ====================

    /**
     * Выполняет LLM запрос с шаблоном промпта.
     *
     * @param templateName имя шаблона (без .ftl суффикса)
     * @param params       параметры для шаблона
     * @return ответ LLM как строка
     */
    public Mono<String> callWithTemplate(String templateName, Map<String, Object> params) {
        return callWithTemplate(templateName, params, ModelCapability.BALANCED);
    }

    /**
     * Выполняет LLM запрос с шаблоном промпта и указанной capability.
     *
     * @param templateName имя шаблона
     * @param params       параметры для шаблона
     * @param capability   требуемая capability модели
     * @return ответ LLM как строка
     */
    public Mono<String> callWithTemplate(
            String templateName,
            Map<String, Object> params,
            ModelCapability capability) {
        return promptService.renderAsync(templateName, params)
                .flatMap(prompt -> call(prompt, capability))
                .doOnError(e -> log.error("Шаблонный вызов LLM завершился ошибкой для {}: {}", templateName, e.getMessage()));
    }

    /**
     * Выполняет LLM запрос с шаблоном и ожиданием JSON ответа.
     *
     * @param templateName имя шаблона
     * @param params       параметры для шаблона
     * @param capability   требуемая capability модели
     * @return ответ LLM как строка (JSON)
     */
    public Mono<String> callWithTemplateForJson(
            String templateName,
            Map<String, Object> params,
            ModelCapability capability) {
        return promptService.renderAsync(templateName, params)
                .flatMap(prompt -> callForJson(prompt, capability))
                .doOnError(e -> log.error("Шаблонный JSON-вызов LLM завершился ошибкой для {}: {}", templateName, e.getMessage()));
    }

    /**
     * Выполняет LLM запрос с шаблоном, ожиданием JSON ответа и возвращает информацию о токенах.
     *
     * @param templateName имя шаблона
     * @param params       параметры для шаблона
     * @param capability   требуемая capability модели
     * @return ответ с токенами
     */
    public Mono<TokenUsageResponse> callWithTemplateForJsonWithTokenUsage(
            String templateName,
            Map<String, Object> params,
            ModelCapability capability) {
        return callWithTemplateForJsonWithTokenUsage(templateName, params, capability, (Integer) null);
    }

    public Mono<TokenUsageResponse> callWithTemplateForJsonWithTokenUsage(
            String templateName,
            Map<String, Object> params,
            ModelCapability capability,
            Integer maxOutputTokens) {
        return promptService.renderAsync(templateName, params)
                .flatMap(prompt -> defaultLlmClient.callChatWithTokenUsage(new Prompt(prompt), capability, true, false, maxOutputTokens)
                        .map(response -> new TokenUsageResponse(
                                response.text(),
                                response.promptTokens(),
                                response.completionTokens(),
                                null,
                                response.modelName()
                        )))
                .doOnError(e -> log.error("Шаблонный JSON-вызов LLM с учетом токенов завершился ошибкой для {}: {}", templateName, e.getMessage()));
    }

    public Mono<TokenUsageResponse> callWithTemplateForJsonWithTokenUsage(
            String templateName,
            Map<String, Object> params,
            ModelCapability capability,
            LlmRequestOptions options) {
        LlmRequestOptions safeOptions = options == null
                ? LlmRequestOptions.ollama(true, false, null)
                : options;

        return promptService.renderAsync(templateName, params)
                .flatMap(prompt -> safeOptions.isOpenAi()
                        ? callOpenAiWithTokenUsage(prompt, capability, safeOptions)
                        : defaultLlmClient.callChatWithTokenUsage(
                                        new Prompt(prompt),
                                        capability,
                                        safeOptions.json(),
                                        safeOptions.applySystemPrompt(),
                                        safeOptions.maxOutputTokens(),
                                        safeOptions.modelName())
                                .map(response -> new TokenUsageResponse(
                                        response.text(),
                                        response.promptTokens(),
                                        response.completionTokens(),
                                        null,
                                        response.modelName()
                                )))
                .doOnError(e -> log.error("Шаблонный JSON-вызов LLM через поставщика {} завершился ошибкой для {}: {}",
                        safeOptions.effectiveProvider(), templateName, e.getMessage()));
    }

    private Mono<TokenUsageResponse> callOpenAiWithTokenUsage(
            String prompt,
            ModelCapability capability,
            LlmRequestOptions options) {
        return llmRouterService.getOpenAiModelFor(capability, options.modelName())
                .flatMap(model -> openAiResponsesClient.call(prompt, new OpenAiResponsesClient.OpenAiRequestOptions(
                                model,
                                options.json(),
                                 options.maxOutputTokens(),
                                 options.structuredOutputSchema(),
                                 options.tools(),
                                 options.toolChoice(),
                                 options.inputItems(),
                                 options.previousResponseId(),
                                 options.store()))
                         .map(response -> new TokenUsageResponse(
                                 response.text(),
                                 response.inputTokens(),
                                 response.outputTokens(),
                                 response.responseId(),
                                 model
                         )));
    }

    // ==================== Вызовы с объектом Prompt ====================

    /**
     * Выполняет LLM запрос с объектом Prompt.
     *
     * @param prompt     объект Prompt
     * @param capability требуемая capability модели
     * @return кортеж (ответ, промпт)
     */
    public Mono<Tuple2<String, Prompt>> callWithPrompt(Prompt prompt, ModelCapability capability) {
        return defaultLlmClient.callChat(prompt, capability)
                .doOnError(e -> log.error("Вызов LLM с Prompt завершился ошибкой: {}", e.getMessage()));
    }

    /**
     * Выполняет LLM запрос с объектом Prompt и JSON форматом.
     *
     * @param prompt     объект Prompt
     * @param capability требуемая capability модели
     * @return кортеж (ответ, промпт)
     */
    public Mono<Tuple2<String, Prompt>> callWithPromptForJson(Prompt prompt, ModelCapability capability) {
        return defaultLlmClient.callChat(prompt, capability, true)
                .doOnError(e -> log.error("JSON-вызов LLM с Prompt завершился ошибкой: {}", e.getMessage()));
    }

    // ==================== Streaming Calls ====================

    /**
     * Выполняет потоковый LLM запрос.
     *
     * @param prompt     промпт для LLM
     * @param capability требуемая capability модели
     * @return поток ответов LLM
     */
    public Flux<String> stream(String prompt, ModelCapability capability) {
        return defaultLlmClient.streamChat(new Prompt(prompt), capability)
                .doOnError(e -> log.error("Потоковый вызов LLM завершился ошибкой: {}", e.getMessage()));
    }

    /**
     * Выполняет потоковый LLM запрос с объектом Prompt.
     *
     * @param prompt     объект Prompt
     * @param capability требуемая capability модели
     * @return поток ответов LLM
     */
    public Flux<String> streamWithPrompt(Prompt prompt, ModelCapability capability) {
        return defaultLlmClient.streamChat(prompt, capability)
                .doOnError(e -> log.error("Потоковый вызов LLM с Prompt завершился ошибкой: {}", e.getMessage()));
    }

    /**
     * Выполняет потоковый LLM запрос с полным ChatResponse.
     *
     * @param prompt     объект Prompt
     * @param capability требуемая capability модели
     * @return поток ChatResponse
     */
    public Flux<ChatResponse> streamChatResponse(Prompt prompt, ModelCapability capability) {
        return defaultLlmClient.streamChatResponse(prompt, capability, true)
                .doOnError(e -> log.error("Потоковый вызов LLM с ChatResponse завершился ошибкой: {}", e.getMessage()));
    }

    // ==================== Convenience Methods ====================

    /**
     * Выполняет быстрый LLM запрос (FASTEST capability).
     *
     * @param prompt промпт для LLM
     * @return ответ LLM
     */
    public Mono<String> callFast(String prompt) {
        return call(prompt, ModelCapability.FASTEST);
    }

    /**
     * Выполняет качественный LLM запрос (BALANCED capability).
     *
     * @param prompt промпт для LLM
     * @return ответ LLM
     */
    public Mono<String> callQuality(String prompt) {
        return call(prompt, ModelCapability.BALANCED);
    }

    /**
     * Выполняет надежный LLM запрос (FAST_RELIABLE capability).
     *
     * @param prompt промпт для LLM
     * @return ответ LLM
     */
    public Mono<String> callReliable(String prompt) {
        return call(prompt, ModelCapability.FAST_RELIABLE);
    }

    /**
     * Выполняет LLM запрос с визуальными возможностями (VISION capability).
     *
     * @param prompt промпт для LLM
     * @return ответ LLM
     */
    public Mono<String> callVision(String prompt) {
        return call(prompt, ModelCapability.VISION);
    }

    /**
     * Предоставляет доступ к PromptService для продвинутых сценариев.
     *
     * @return PromptService
     */
    public PromptService getPromptService() {
        return promptService;
    }

    // ==================== Token Usage Methods ====================

    /**
     * Выполняет LLM запрос и возвращает ответ с информацией о токенах.
     *
     * @param prompt     промпт для LLM
     * @param capability требуемая capability модели
     * @return ответ с токенами
     */
    public Mono<TokenUsageResponse> callWithTokenUsage(String prompt, ModelCapability capability) {
        return defaultLlmClient.callChatWithTokenUsage(new Prompt(prompt), capability)
                .map(response -> new TokenUsageResponse(
                        response.text(),
                        response.promptTokens(),
                        response.completionTokens(),
                        null,
                        response.modelName()
                ))
                .doOnError(e -> log.error("Вызов LLM с учетом токенов завершился ошибкой: {}", e.getMessage()));
    }

    /**
     * Выполняет LLM запрос с шаблоном и возвращает ответ с информацией о токенах.
     *
     * @param templateName имя шаблона
     * @param params       параметры для шаблона
     * @param capability   требуемая capability модели
     * @return ответ с токенами
     */
    public Mono<TokenUsageResponse> callWithTemplateForTokenUsage(
            String templateName,
            Map<String, Object> params,
            ModelCapability capability) {
        return promptService.renderAsync(templateName, params)
                .flatMap(prompt -> callWithTokenUsage(prompt, capability))
                .doOnError(e -> log.error("Шаблонный вызов LLM с учетом токенов завершился ошибкой для {}: {}", templateName, e.getMessage()));
    }

    /**
     * Ответ LLM с информацией о токенах.
     */
    public record TokenUsageResponse(
            String text,
            long promptTokens,
            long completionTokens,
            String providerResponseId,
            String modelName
    ) {
        public TokenUsageResponse(String text, long promptTokens, long completionTokens) {
            this(text, promptTokens, completionTokens, null, null);
        }

        public TokenUsageResponse(String text, long promptTokens, long completionTokens, String providerResponseId) {
            this(text, promptTokens, completionTokens, providerResponseId, null);
        }

        public long totalTokens() {
            return promptTokens + completionTokens;
        }
    }
}
