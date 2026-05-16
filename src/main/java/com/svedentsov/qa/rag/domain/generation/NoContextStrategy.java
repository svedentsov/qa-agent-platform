package com.svedentsov.qa.rag.domain.generation;

import com.svedentsov.qa.rag.domain.model.RagAnswer;
import org.springframework.ai.chat.prompt.Prompt;
import reactor.core.publisher.Mono;

public interface NoContextStrategy {

    Mono<RagAnswer> handle(Prompt prompt, String modelName);

    default Mono<RagAnswer> handle(Prompt prompt) {
        return handle(prompt, null);
    }
}
