package com.svedentsov.qa.shared.llm;

import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.aop.LlmQuotaCheck;
import com.svedentsov.qa.shared.llm.aop.LlmUsageTracking;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaChatOptions;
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
    public Mono<ChatResponse> call(Prompt prompt, OllamaChatOptions options) {
        log.debug("Выполнение не-потокового вызова к LLM. {}", formatOptionsForLogging(options));
        return Mono.fromCallable(() -> {
                    try {
                        return chatClient.prompt(prompt)
                                .options(options)
                                .call()
                                .chatResponse();
                    } catch (Exception e) {
                        log.error("Ошибка при вызове Ollama API: {}", e.getMessage(), e);
                        throw new ProcessingException("Ошибка при вызове AI-сервиса: " + e.getMessage(), e);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Override
    @LlmQuotaCheck
    @LlmUsageTracking
    public Flux<ChatResponse> stream(Prompt prompt, OllamaChatOptions options) {
        log.debug("Выполнение потокового вызова к LLM. {}", formatOptionsForLogging(options));
        return Flux.defer(() -> {
                    try {
                        return chatClient.prompt(prompt)
                                .options(options)
                                .stream()
                                .chatResponse();
                    } catch (Exception e) {
                        log.error("Ошибка при потоковом вызове Ollama API: {}", e.getMessage(), e);
                        throw new ProcessingException("Ошибка при вызове AI-сервиса: " + e.getMessage(), e);
                    }
                })
                .subscribeOn(Schedulers.boundedElastic());
    }

    private String formatOptionsForLogging(OllamaChatOptions options) {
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
        if (options.getNumPredict() != null) {
            joiner.add("numPredict=" + options.getNumPredict());
        }
        return joiner.toString();
    }
}
