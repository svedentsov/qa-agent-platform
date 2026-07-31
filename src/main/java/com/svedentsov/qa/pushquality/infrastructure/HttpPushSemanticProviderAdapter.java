package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushSemanticProviderPort;
import com.svedentsov.qa.pushquality.application
        .PushSemanticLlmRequestSecurityGuard.SecuredRequest;
import com.svedentsov.qa.pushquality.infrastructure
        .PushSemanticProviderConfiguration.PushSemanticProviderSettings;
import com.svedentsov.qa.shared.llm.LlmRequestOptions;
import com.svedentsov.qa.shared.llm.OllamaRuntimeOptions;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeoutException;

/**
 * Calls Ollama's raw non-streaming chat endpoint without passing through a
 * generic client that could discard response side-channel fields.
 */
@Component
public final class HttpPushSemanticProviderAdapter
        implements PushSemanticProviderPort {

    private final WebClient client;
    private final PushSemanticProviderSettings settings;

    public HttpPushSemanticProviderAdapter(
            @Qualifier("pushSemanticProviderWebClient")
            WebClient client,
            PushSemanticProviderSettings settings
    ) {
        this.client = Objects.requireNonNull(client, "client");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    @Override
    public Mono<String> execute(SecuredRequest request) {
        Objects.requireNonNull(request, "request");
        Map<String, Object> body = requestBody(request);
        return client.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .bodyValue(body)
                .exchangeToMono(response -> {
                    if (!response.statusCode().is2xxSuccessful()) {
                        return response.releaseBody()
                                .then(Mono.error(failed(
                                        Failure.HTTP_ERROR,
                                        null
                                )));
                    }
                    long contentLength = response.headers()
                            .contentLength()
                            .orElse(-1L);
                    if (contentLength
                            > settings.maxResponseBytes()) {
                        return response.releaseBody()
                                .then(Mono.error(failed(
                                        Failure.RESPONSE_TOO_LARGE,
                                        null
                                )));
                    }
                    return response.bodyToMono(String.class);
                })
                .timeout(settings.responseTimeout())
                .switchIfEmpty(Mono.error(failed(
                        Failure.UNAVAILABLE,
                        null
                )))
                .onErrorMap(
                        TimeoutException.class,
                        error -> failed(Failure.TIMEOUT, error)
                )
                .onErrorMap(
                        DataBufferLimitException.class,
                        error -> failed(
                                Failure.RESPONSE_TOO_LARGE,
                                error
                        )
                )
                .onErrorMap(
                        error -> !(error
                                instanceof ProviderCallException),
                        error -> failed(Failure.UNAVAILABLE, error)
                );
    }

    private static Map<String, Object> requestBody(
            SecuredRequest request
    ) {
        LlmRequestOptions options = request.requestOptions();
        OllamaRuntimeOptions runtime = Objects.requireNonNull(
                options.ollamaRuntimeOptions(),
                "ollamaRuntimeOptions"
        );
        Map<String, Object> generation = new LinkedHashMap<>();
        generation.put("temperature", runtime.temperature());
        generation.put("seed", runtime.seed());
        generation.put("num_ctx", runtime.numContextTokens());
        generation.put("top_p", runtime.topP());
        generation.put("top_k", runtime.topK());
        generation.put("min_p", runtime.minP());
        generation.put("repeat_penalty", runtime.repeatPenalty());
        generation.put("num_predict", options.maxOutputTokens());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", options.modelName());
        body.put("messages", List.of(
                Map.of(
                        "role", "system",
                        "content", request.promptEnvelope()
                                .systemMessage()
                ),
                Map.of(
                        "role", "user",
                        "content", request.promptEnvelope()
                                .userMessage()
                )
        ));
        body.put("stream", false);
        body.put(
                "format",
                options.structuredOutputSchema().schema()
        );
        body.put("options", generation);
        body.put(
                "think",
                runtime.reasoningLevel()
                        .name()
                        .toLowerCase(Locale.ROOT)
        );
        return body;
    }

    private static ProviderCallException failed(
            Failure failure,
            Throwable cause
    ) {
        return new ProviderCallException(failure, cause);
    }
}
