package com.example.ragollama.shared.llm;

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
 * <p>
 * В эту версию добавлена интеграция с {@link SystemPromptAdvisor} для
 * динамического внедрения "личностных" инструкций в промпт.
 */
@Component
public class LlmClient {

    private final LlmGateway llmGateway;
    private final LlmRouterService llmRouterService;
    private final ResilientLlmExecutor resilientExecutor;
    private final SystemPromptAdvisor systemPromptAdvisor;

    /**
     * Конструктор для внедрения зависимостей.
     */
    public LlmClient(
            LlmGateway llmGateway,
            LlmRouterService llmRouterService,
            ResilientLlmExecutor resilientExecutor,
            SystemPromptAdvisor systemPromptAdvisor
    ) {
        this.llmGateway = llmGateway;
        this.llmRouterService = llmRouterService;
        this.resilientExecutor = resilientExecutor;
        this.systemPromptAdvisor = systemPromptAdvisor;
    }


    /**
     * Выполняет асинхронный, не-потоковый вызов к LLM.
     *
     * @param prompt     Промпт для LLM.
     * @param capability Требуемый уровень возможностей модели.
     * @return {@link Mono}, который по завершении будет содержать кортеж (Tuple2) с текстовым ответом и самим промптом.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability) {
        return callChat(prompt, capability, false);
    }

    /**
     * Выполняет асинхронный, не-потоковый вызов к LLM с возможностью запросить JSON-ответ.
     * <p>
     * Перед выполнением запроса, метод обогащает промпт динамической "личностной" инструкцией.
     *
     * @param prompt     Промпт для LLM.
     * @param capability Требуемый уровень возможностей модели.
     * @param isJson     {@code true}, если требуется ответ в формате JSON.
     * @return {@link Mono}, который по завершении будет содержать кортеж (Tuple2) с текстовым ответом и самим промптом.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson) {
        return Mono.zip(
                llmRouterService.getModelFor(capability),
                systemPromptAdvisor.getPersonalityInjection().defaultIfEmpty("")
        ).flatMap(tuple -> {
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
     * Выполняет потоковый вызов к LLM, обогащая промпт "личностью".
     *
     * @param prompt     Промпт для LLM.
     * @param capability Требуемый уровень возможностей модели.
     * @return {@link Flux}, который будет эмитить части ответа по мере их генерации.
     */
    public Flux<String> streamChat(Prompt prompt, ModelCapability capability) {
        return Mono.zip(
                        llmRouterService.getModelFor(capability),
                        systemPromptAdvisor.getPersonalityInjection().defaultIfEmpty("")
                )
                .flatMapMany(tuple -> {
                    String modelName = tuple.getT1();
                    String personalityInjection = tuple.getT2();
                    Prompt finalPrompt = injectPersonality(prompt, personalityInjection);
                    OllamaOptions options = buildOptions(modelName, false);

                    return resilientExecutor.executeStream(() -> llmGateway.stream(finalPrompt, options))
                            .map(chatResponse -> chatResponse.getResult().getOutput().getText());
                });
    }

    /**
     * Внедряет поведенческую инструкцию в начало промпта.
     */
    private Prompt injectPersonality(Prompt originalPrompt, String injection) {
        if (injection == null || injection.isBlank()) {
            return originalPrompt;
        }
        // Создаем новый промпт, добавляя инструкцию в начало.
        // Это более надежно, чем модификация существующих инструкций.
        String newContent = injection + "\n\n---\n\n" + originalPrompt.getContents();
        return new Prompt(newContent, originalPrompt.getOptions());
    }

    /**
     * Собирает объект {@link OllamaOptions} для вызова API.
     */
    private OllamaOptions buildOptions(String modelName, boolean isJson) {
        OllamaOptions options = new OllamaOptions();
        options.setModel(modelName);
        if (isJson) {
            options.setFormat("json");
        }
        return options;
    }

    /**
     * Преобразует низкоуровневый {@link ChatResponse} в наш унифицированный доменный объект.
     */
    private LlmResponse toLlmResponse(ChatResponse chatResponse) {
        return new LlmResponse(
                chatResponse.getResult().getOutput().getText(),
                chatResponse.getMetadata().getUsage(),
                chatResponse.getMetadata()
        );
    }
}
