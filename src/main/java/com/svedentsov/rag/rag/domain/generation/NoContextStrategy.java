package com.svedentsov.rag.rag.domain.generation;

import com.svedentsov.rag.rag.domain.model.RagAnswer;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;

@FunctionalInterface
public interface NoContextStrategy {
    Mono<RagAnswer> handle(Prompt prompt);
}
