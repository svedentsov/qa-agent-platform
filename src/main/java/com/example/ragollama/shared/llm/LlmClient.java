package com.example.ragollama.shared.llm;

import com.example.ragollama.agent.finops.domain.LlmUsageTracker;
import com.example.ragollama.consciousness.SystemPromptAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;
import reactor.util.function.Tuples;

/**
 * Клиент-оркестратор для взаимодействия с LLM.
 */
@Component
public class LlmClient {

    private final LlmGateway llmGateway;
    private final LlmRouterService llmRouterService;
    private final ResilientLlmExecutor resilientExecutor;
    private final SystemPromptAdvisor systemPromptAdvisor;
    private final LlmUsageTracker usageTracker;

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
     * Базовый метод вызова чата.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability) {
        return callChat(prompt, capability, false, false);
    }

    /**
     * Метод для вызова с ожиданием JSON (используется агентами).
     * Агентам обычно НЕ нужна "личность" (болтовня), им нужны четкие инструкции.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson) {
        // Для технических агентов личность отключаем по умолчанию, чтобы не сбивать JSON-вывод
        return callChat(prompt, capability, isJson, false);
    }

    /**
     * Полный метод вызова.
     */
    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson, boolean applySystemPrompt) {
        Mono<String> systemInstructionMono = applySystemPrompt
                ? systemPromptAdvisor.getPersonalityInjection()
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability), systemInstructionMono)
                .flatMap(tuple -> {
                    String modelName = tuple.getT1();
                    String systemInstruction = tuple.getT2();

                    Prompt finalPrompt = injectSystemMessage(prompt, systemInstruction);
                    OllamaOptions options = buildOptions(modelName, isJson);

                    return resilientExecutor.execute(() -> llmGateway.call(finalPrompt, options))
                            .map(chatResponse -> Tuples.of(
                                    chatResponse.getResult().getOutput().getText(),
                                    finalPrompt
                            ));
                });
    }

    /**
     * Потоковый чат (используется для RAG и общения с пользователем).
     * Здесь системный промпт всегда полезен.
     */
    public Flux<String> streamChat(Prompt prompt, ModelCapability capability) {
        // Для чата с пользователем включаем системный промпт по умолчанию
        return streamChat(prompt, capability, true);
    }

    public Flux<String> streamChat(Prompt prompt, ModelCapability capability, boolean applySystemPrompt) {
        Mono<String> systemInstructionMono = applySystemPrompt
                ? systemPromptAdvisor.getPersonalityInjection()
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability), systemInstructionMono)
                .flatMapMany(tuple -> {
                    String modelName = tuple.getT1();
                    String systemInstruction = tuple.getT2();

                    Prompt finalPrompt = injectSystemMessage(prompt, systemInstruction);
                    OllamaOptions options = buildOptions(modelName, false);

                    return resilientExecutor.executeStream(() -> llmGateway.stream(finalPrompt, options))
                            .map(chatResponse -> chatResponse.getResult().getOutput().getText());
                });
    }

    /**
     * Потоковый чат с возвратом полного объекта ChatResponse (включая метаданные),
     * а не просто строки.
     */
    public Flux<ChatResponse> streamChatResponse(Prompt prompt, ModelCapability capability, boolean applySystemPrompt) {
        Mono<String> systemInstructionMono = applySystemPrompt
                ? systemPromptAdvisor.getPersonalityInjection()
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability), systemInstructionMono)
                .flatMapMany(tuple -> {
                    String modelName = tuple.getT1();
                    String systemInstruction = tuple.getT2();

                    Prompt finalPrompt = injectSystemMessage(prompt, systemInstruction);
                    OllamaOptions options = buildOptions(modelName, false);

                    // Возвращаем поток ChatResponse, чтобы вызывающий код мог извлечь Usage
                    return resilientExecutor.executeStream(() -> llmGateway.stream(finalPrompt, options));
                });
    }

    private Prompt injectSystemMessage(Prompt originalPrompt, String systemInstruction) {
        if (systemInstruction == null || systemInstruction.isBlank()) {
            return originalPrompt;
        }
        String newContent = systemInstruction + "\n\n" + originalPrompt.getContents();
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
}
