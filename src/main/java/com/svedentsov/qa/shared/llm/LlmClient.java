package com.svedentsov.qa.shared.llm;

import com.svedentsov.qa.agent.finops.domain.LlmUsageTracker;
import com.svedentsov.qa.consciousness.SystemPromptAdvisor;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.ai.ollama.api.ThinkOption;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.function.Tuple2;
import reactor.util.function.Tuples;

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

    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability) {
        return callChat(prompt, capability, false, false);
    }

    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson) {
        return callChat(prompt, capability, isJson, false);
    }

    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson, boolean applySystemPrompt) {
        return callChat(prompt, capability, isJson, applySystemPrompt, null);
    }

    public Mono<Tuple2<String, Prompt>> callChat(Prompt prompt, ModelCapability capability, boolean isJson, boolean applySystemPrompt, String modelNameOverride) {
        return callChat(prompt, capability, isJson, applySystemPrompt, modelNameOverride, null);
    }

    public Mono<Tuple2<String, Prompt>> callChat(
            Prompt prompt,
            ModelCapability capability,
            boolean isJson,
            boolean applySystemPrompt,
            String modelNameOverride,
            Integer maxOutputTokens
    ) {
        Mono<String> systemInstructionMono = applySystemPrompt
                ? systemPromptAdvisor.getPersonalityInjection()
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability, modelNameOverride), systemInstructionMono)
                .flatMap(tuple -> {
                    String modelName = tuple.getT1();
                    String systemInstruction = tuple.getT2();

                    Prompt finalPrompt = injectSystemMessage(prompt, systemInstruction);
                    OllamaChatOptions options = buildOptions(modelName, isJson);
                    applyMaxOutputTokens(options, maxOutputTokens);

                    return resilientExecutor.execute(() -> llmGateway.call(finalPrompt, options), options)
                            .map(chatResponse -> Tuples.of(
                                    chatResponse.getResult().getOutput().getText(),
                                    finalPrompt
                            ));
                });
    }

    public Flux<String> streamChat(Prompt prompt, ModelCapability capability) {
        return streamChat(prompt, capability, true);
    }

    public Flux<String> streamChat(Prompt prompt, ModelCapability capability, boolean applySystemPrompt) {
        return streamChat(prompt, capability, applySystemPrompt, null);
    }

    public Flux<String> streamChat(Prompt prompt, ModelCapability capability, boolean applySystemPrompt, String modelNameOverride) {
        return streamChat(prompt, capability, applySystemPrompt, modelNameOverride, null);
    }

    public Flux<String> streamChat(
            Prompt prompt,
            ModelCapability capability,
            boolean applySystemPrompt,
            String modelNameOverride,
            Integer maxOutputTokens
    ) {
        Mono<String> systemInstructionMono = applySystemPrompt
                ? systemPromptAdvisor.getPersonalityInjection()
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability, modelNameOverride), systemInstructionMono)
                .flatMapMany(tuple -> {
                    String modelName = tuple.getT1();
                    String systemInstruction = tuple.getT2();

                    Prompt finalPrompt = injectSystemMessage(prompt, systemInstruction);
                    OllamaChatOptions options = buildOptions(modelName, false);
                    applyMaxOutputTokens(options, maxOutputTokens);

                    return resilientExecutor.executeStream(() -> llmGateway.stream(finalPrompt, options), options)
                            .map(chatResponse -> chatResponse.getResult().getOutput().getText());
                });
    }

    public Flux<ChatResponse> streamChatResponse(Prompt prompt, ModelCapability capability, boolean applySystemPrompt) {
        return streamChatResponse(prompt, capability, applySystemPrompt, null);
    }

    public Flux<ChatResponse> streamChatResponse(Prompt prompt, ModelCapability capability, boolean applySystemPrompt, String modelNameOverride) {
        return streamChatResponse(prompt, capability, applySystemPrompt, modelNameOverride, null);
    }

    public Flux<ChatResponse> streamChatResponse(
            Prompt prompt,
            ModelCapability capability,
            boolean applySystemPrompt,
            String modelNameOverride,
            Integer maxOutputTokens
    ) {
        Mono<String> systemInstructionMono = applySystemPrompt
                ? systemPromptAdvisor.getPersonalityInjection()
                : Mono.just("");

        return Mono.zip(llmRouterService.getModelFor(capability, modelNameOverride), systemInstructionMono)
                .flatMapMany(tuple -> {
                    String modelName = tuple.getT1();
                    String systemInstruction = tuple.getT2();

                    Prompt finalPrompt = injectSystemMessage(prompt, systemInstruction);
                    OllamaChatOptions options = buildOptions(modelName, false);
                    applyMaxOutputTokens(options, maxOutputTokens);

                    return resilientExecutor.executeStream(() -> llmGateway.stream(finalPrompt, options), options);
                });
    }

    /**
     * Выполняет LLM запрос и возвращает ответ с информацией о токенах.
     */
    public Mono<TokenUsageResult> callChatWithTokenUsage(Prompt prompt, ModelCapability capability) {
        return callChatWithTokenUsage(prompt, capability, false, false);
    }

    /**
     * Выполняет LLM запрос и возвращает ответ с информацией о токенах.
     */
    public Mono<TokenUsageResult> callChatWithTokenUsage(Prompt prompt, ModelCapability capability, boolean isJson, boolean applySystemPrompt) {
        return callChatWithTokenUsage(prompt, capability, isJson, applySystemPrompt, null);
    }

    public Mono<TokenUsageResult> callChatWithTokenUsage(
            Prompt prompt,
            ModelCapability capability,
            boolean isJson,
            boolean applySystemPrompt,
            Integer maxOutputTokens) {
        return callChatWithTokenUsage(prompt, capability, isJson, applySystemPrompt, maxOutputTokens, null);
    }

    public Mono<TokenUsageResult> callChatWithTokenUsage(
            Prompt prompt,
            ModelCapability capability,
            boolean isJson,
            boolean applySystemPrompt,
            Integer maxOutputTokens,
            String modelNameOverride) {
        return callChatWithTokenUsage(
                prompt,
                capability,
                new LlmRequestOptions(
                        LlmProvider.OLLAMA,
                        modelNameOverride,
                        isJson,
                        applySystemPrompt,
                        maxOutputTokens
                )
        );
    }

    public Mono<TokenUsageResult> callChatWithTokenUsage(
            Prompt prompt,
            ModelCapability capability,
            LlmRequestOptions requestOptions
    ) {
        LlmRequestOptions safeOptions = requestOptions == null
                ? LlmRequestOptions.ollama(false, false, null)
                : requestOptions;
        if (safeOptions.effectiveProvider() != LlmProvider.OLLAMA) {
            return Mono.error(new IllegalArgumentException(
                    "LlmClient supports only Ollama request options"
            ));
        }
        Mono<String> systemInstructionMono = safeOptions.applySystemPrompt()
                ? systemPromptAdvisor.getPersonalityInjection()
                : Mono.just("");

        return Mono.zip(
                        llmRouterService.getModelFor(
                                capability,
                                safeOptions.modelName()
                        ),
                        systemInstructionMono
                )
                .flatMap(tuple -> {
                    String modelName = tuple.getT1();
                    String systemInstruction = tuple.getT2();

                    Prompt finalPrompt = injectSystemMessage(prompt, systemInstruction);
                    OllamaChatOptions options = buildOptions(
                            modelName,
                            safeOptions
                    );

                    return resilientExecutor.execute(() -> llmGateway.call(finalPrompt, options), options)
                            .map(chatResponse -> {
                                String text = chatResponse.getResult().getOutput().getText();
                                var usage = chatResponse.getMetadata().getUsage();
                                long promptTokens = usage != null ? usage.getPromptTokens() : 0;
                                long completionTokens = usage != null ? usage.getCompletionTokens() : 0;
                                return new TokenUsageResult(text, promptTokens, completionTokens, modelName);
                            });
                });
    }

    /**
     * Результат LLM вызова с информацией о токенах.
     */
    public record TokenUsageResult(
            String text,
            long promptTokens,
            long completionTokens,
            String modelName
    ) {
        public long totalTokens() {
            return promptTokens + completionTokens;
        }
    }

    private Prompt injectSystemMessage(Prompt originalPrompt, String systemInstruction) {
        if (systemInstruction == null || systemInstruction.isBlank()) {
            return originalPrompt;
        }
        String newContent = systemInstruction + "\n\n" + originalPrompt.getContents();
        return new Prompt(newContent, originalPrompt.getOptions());
    }

    private OllamaChatOptions buildOptions(String modelName, boolean isJson) {
        return buildOptions(
                modelName,
                LlmRequestOptions.ollama(isJson, false, null)
        );
    }

    private OllamaChatOptions buildOptions(
            String modelName,
            LlmRequestOptions requestOptions
    ) {
        OllamaChatOptions options = new OllamaChatOptions();
        options.setModel(modelName);
        options.setInternalToolExecutionEnabled(false);
        if (requestOptions.hasStructuredOutputSchema()) {
            options.setFormat(
                    requestOptions.structuredOutputSchema().schema()
            );
        } else if (requestOptions.json()) {
            options.setFormat("json");
        }
        applyMaxOutputTokens(options, requestOptions.maxOutputTokens());
        applyRuntimeOptions(options, requestOptions.ollamaRuntimeOptions());
        return options;
    }

    private void applyRuntimeOptions(
            OllamaChatOptions options,
            OllamaRuntimeOptions runtimeOptions
    ) {
        if (runtimeOptions == null) {
            return;
        }
        options.setTemperature(runtimeOptions.temperature());
        options.setSeed(runtimeOptions.seed());
        options.setNumCtx(runtimeOptions.numContextTokens());
        options.setTopP(runtimeOptions.topP());
        options.setTopK(runtimeOptions.topK());
        options.setMinP(runtimeOptions.minP());
        options.setRepeatPenalty(runtimeOptions.repeatPenalty());
        options.setThinkOption(switch (runtimeOptions.reasoningLevel()) {
            case LOW -> ThinkOption.ThinkLevel.LOW;
            case MEDIUM -> ThinkOption.ThinkLevel.MEDIUM;
            case HIGH -> ThinkOption.ThinkLevel.HIGH;
        });
    }

    private void applyMaxOutputTokens(OllamaChatOptions options, Integer maxOutputTokens) {
        if (maxOutputTokens != null && maxOutputTokens > 0) {
            options.setNumPredict(maxOutputTokens);
        }
    }
}
