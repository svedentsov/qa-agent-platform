package com.example.ragollama.shared.llm;

import com.example.ragollama.shared.llm.aop.LlmQuotaCheck;
import com.example.ragollama.shared.llm.aop.LlmUsageTracking;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.StringJoiner;

@Slf4j
@Component
@RequiredArgsConstructor
public class DefaultLlmGateway implements LlmGateway {

    private final ChatClient chatClient;

    @Override
    @LlmQuotaCheck
    @LlmUsageTracking
    public Mono<ChatResponse> call(Prompt prompt, OllamaOptions options) {
        log.debug("Выполнение не-потокового вызова к LLM. {}", formatOptionsForLogging(options));
        return Mono.fromCallable(() -> chatClient.prompt(prompt)
                        .options(options)
                        .call()
                        .chatResponse())
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    @LlmQuotaCheck
    @LlmUsageTracking
    public Flux<ChatResponse> stream(Prompt prompt, OllamaOptions options) {
        log.debug("Выполнение потокового вызова к LLM. {}", formatOptionsForLogging(options));
        return Flux.defer(() -> chatClient.prompt(prompt)
                        .options(options)
                        .stream()
                        .chatResponse())
                .subscribeOn(Schedulers.boundedElastic());
    }

    private String formatOptionsForLogging(OllamaOptions options) {
        if (options == null) {
            return "Параметры: []";
        }

        StringJoiner joiner = new StringJoiner(", ", "Параметры: [", "]");
        if (options.getModel() != null) {
            joiner.add("model=" + options.getModel());
        }
        if (options.getTemperature() != null) {
            joiner.add("temperature=" + options.getTemperature());
        }
        if (options.getTopK() != null) {
            joiner.add("topK=" + options.getTopK());
        }
        if (options.getTopP() != null) {
            joiner.add("topP=" + options.getTopP());
        }
        if (options.getFormat() != null) {
            joiner.add("format=" + options.getFormat());
        }
        return joiner.toString();
    }
}
