package com.example.ragollama.rag.retrieval;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import reactor.core.publisher.Mono;

import java.util.List;

public interface RetrievalSource {

    Mono<List<Document>> retrieve(String query, Filter.Expression filter, int limit, double threshold);

    default boolean shouldExecute(String query) {
        return true;
    }

    String getName();
}
