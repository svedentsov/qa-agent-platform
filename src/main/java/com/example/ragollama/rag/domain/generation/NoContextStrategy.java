package com.example.ragollama.rag.domain.generation;

import com.example.ragollama.rag.domain.model.RagAnswer;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface NoContextStrategy {
    Mono<RagAnswer> handle(Prompt prompt);
}
