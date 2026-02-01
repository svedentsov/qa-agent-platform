package com.example.ragollama.rag.retrieval.search;

import jakarta.annotation.Nullable;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import reactor.core.publisher.Mono;

import java.util.List;

public interface VectorSearchService {
    Mono<List<Document>> search(List<String> queries, int topK, double similarityThreshold, @Nullable Filter.Expression filter, @Nullable Integer efSearch);
}