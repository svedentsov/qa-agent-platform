package com.example.ragollama.rag.agent;

import reactor.core.publisher.Mono;

import java.util.List;

@FunctionalInterface
public interface QueryEnhancementAgent {

    Mono<List<String>> enhance(String originalQuery);
}
