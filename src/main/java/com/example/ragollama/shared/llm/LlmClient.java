package com.example.ragollama.shared.llm;

import com.example.ragollama.agent.finops.domain.LlmUsageTracker;
import com.example.ragollama.consciousness.SystemPromptAdvisor;
import com.example.ragollama.shared.llm.model.LlmResponse;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;
import reactor.util.function.Tuples;

/**
 * Клиент-оркестратор для взаимодействия с LLM, адаптированный для Project Reactor.
 * Включает корректную логику трекинга использования токенов для потоковых ответов
 * и контекстно-зависимое применение "личности" AI.
 */
@Component
public class LlmClient {

    private final LlmGateway llmGateway;
    private final LlmRouterService llmRouterService;
    private final ResilientLlmExecutor resilientExecutor;
    private final SystemPromptAdvisor systemPromptAdvisor;
    private final LlmUsageTracker usageTracker;

    /**
     * Конструктор для внедрения зависимостей.
     * @param llmGateway Низкоуровневый шлюз для вызова LLM.
     * @param llmRouterService Сервис для выбора модели.
     * @param resilientExecutor Декоратор для отказоустойчивости.
     * @param systemPromptAdvisor Сервис для внедрения "личности".
     * @param usageTracker Сервис для трекинга использования.
     */
    public LlmClient(
            LlmGateway llmGateway,
            LlmRouterService llmRouterService,
            ResilientLlmExecutor resilientExecutor,
            SystemPromptAdvisor systemPromptAdvisor,
            LlmUsageTracker usageTracker
    ) {
        this.llmGateway = llmGateway;
        this.llmRouterService = llmRouterService;
        this.resilientExecutor = resilientExecutor;
        this.systemPromptAdvisor = systemPromptAdvisor;
        this.usageTracker = usageTracker;
    }

    /**
     * Выполняет асинхронный, не-потоковый вызов к LLM с настройками по умолчанию.
     * Не применяет "личность" и не запрашивает JSON-формат.
     *
     * @param prompt     Промпт для LLM.
     * @param capability Требуемый уровень возможностей модели.
     * @return {@link Mono} с кортежем (Tuple2), содержащим текстовый ответ и сам промпт.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability) {
        return callChat(prompt, capability, false, false);
    }

    /**
     * Выполняет асинхронный, не-потоковый вызов к LLM с указанием формата ответа.
     * Не применяет "личность". Этот метод обеспечивает обратную совместимость для агентов.
     *
     * @param prompt     Промпт для LLM.
     * @param capability Требуемый уровень возможностей модели.
     * @param isJson     {@code true}, если требуется ответ в формате JSON.
     * @return {@link Mono} с кортежем (Tuple2), содержащим текстовый ответ и сам промпт.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson) {
        return callChat(prompt, capability, isJson, false);
    }

    /**
     * Выполняет асинхронный, не-потоковый вызов к LLM с полным набором опций.
     *
     * @param prompt           Промпт для LLM.
     * @param capability       Требуемый уровень возможностей модели.
     * @param isJson           {@code true}, если требуется ответ в формате JSON.
     * @param applyPersonality {@code true}, если необходимо применить поведенческую инструкцию.
     * @return {@link Mono} с кортежем (Tuple2), содержащим текстовый ответ и сам промпт.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson, boolean applyPersonality) {
        Mono<String> personalityMono = applyPersonality
                ? systemPromptAdvisor.getPersonalityInjection().defaultIfEmpty("")
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability), personalityMono)
                .flatMap(tuple -> {
                    String modelName = tuple.getT1();
                    String personalityInjection = tuple.getT2();

                    Prompt finalPrompt = injectPersonality(prompt, personalityInjection);
                    OllamaOptions options = buildOptions(modelName, isJson);

                    return resilientExecutor.execute(() -> llmGateway.call(finalPrompt, options))
                            .map(chatResponse -> Tuples.of(
                                    chatResponse.getResult().getOutput().getText(),
                                    finalPrompt
                            ));
                });
    }

    /**
     * Выполняет потоковый вызов к LLM с настройками по умолчанию (без применения "личности").
     *
     * @param prompt     Промпт для LLM.
     * @param capability Требуемый уровень возможностей модели.
     * @return {@link Flux}, который будет эмитить части ответа по мере их генерации.
     */
    public Flux<String> streamChat(Prompt prompt, ModelCapability capability) {
        return streamChat(prompt, capability, false);
    }

    /**
     * Выполняет потоковый вызов к LLM с контекстно-зависимым применением "личности".
     *
     * @param prompt           Промпт для LLM.
     * @param capability       Требуемый уровень возможностей модели.
     * @param applyPersonality {@code true}, если необходимо применить поведенческую инструкцию.
     * @return {@link Flux}, который будет эмитить части ответа по мере их генерации.
     */
    public Flux<String> streamChat(Prompt prompt, ModelCapability capability, boolean applyPersonality) {
        Mono<String> personalityMono = applyPersonality
                ? systemPromptAdvisor.getPersonalityInjection().defaultIfEmpty("")
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability), personalityMono)
                .flatMapMany(tuple -> {
                    String modelName = tuple.getT1();
                    String personalityInjection = tuple.getT2();
                    Prompt finalPrompt = injectPersonality(prompt, personalityInjection);
                    OllamaOptions options = buildOptions(modelName, false);

                    return resilientExecutor.executeStream(() -> llmGateway.stream(finalPrompt, options))
                            .map(chatResponse -> chatResponse.getResult().getOutput().getText());
                });
    }

    private Prompt injectPersonality(Prompt originalPrompt, String injection) {
        if (injection == null || injection.isBlank()) {
            return originalPrompt;
        }
        String newContent = injection + "\n\n---\n\n" + originalPrompt.getContents();
        return new Prompt(newContent, originalPrompt.getOptions());
    }

    private OllamaOptions buildOptions(String modelName, boolean isJson) {
        OllamaOptions options = new OllamaOptions();
        options.setModel(modelName);
        if (isJson) {
            options.setFormat("json");
        }
        return options;
    }

    private LlmResponse toLlmResponse(ChatResponse chatResponse) {
        return new LlmResponse(
                chatResponse.getResult().getOutput().getText(),
                chatResponse.getMetadata().getUsage(),
                chatResponse.getMetadata()
        );
    }
}
