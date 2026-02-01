package com.example.ragollama.optimization.model;

import reactor.core.publisher.Mono;

import java.util.List;

public interface KnowledgeSource {
    String getSourceName();
    Mono<List<String>> findEvidence(String claim);
}
