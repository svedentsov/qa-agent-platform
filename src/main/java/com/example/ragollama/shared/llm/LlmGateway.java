package com.example.ragollama.shared.llm;

import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaOptions;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface LlmGateway {
    Mono<ChatResponse> call(Prompt prompt, OllamaOptions options);
    Flux<ChatResponse> stream(Prompt prompt, OllamaOptions options);
}
