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

import java.util.concurrent.atomic.AtomicReference;

/**
 * Клиент-оркестратор для взаимодействия с LLM, адаптированный для Project Reactor.
 * Включает корректную логику трекинга использования токенов для потоковых ответов.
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
     * Выполняет потоковый вызов к LLM и обеспечивает трекинг использования токенов.
     * <p>
     * Использует оператор {@code doFinally} для перехвата завершения потока и
     * {@link AtomicReference} для хранения последнего чанка, который содержит метаданные.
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

                    // AtomicReference для хранения последнего элемента с метаданными
                    final AtomicReference<ChatResponse> lastResponseRef = new AtomicReference<>();

                    return resilientExecutor.executeStream(() -> llmGateway.stream(finalPrompt, options))
                            .doOnNext(lastResponseRef::set) // Обновляем ссылку на каждый новый элемент
                            .map(chatResponse -> chatResponse.getResult().getOutput().getText())
                            .doFinally(signalType -> { // Выполняется при любом завершении потока
                                ChatResponse lastResponse = lastResponseRef.get();
                                if (lastResponse != null && lastResponse.getMetadata() != null && lastResponse.getMetadata().getUsage() != null) {
                                    usageTracker.trackUsage(modelName, toLlmResponse(lastResponse)).subscribe();
                                }
                            });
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
