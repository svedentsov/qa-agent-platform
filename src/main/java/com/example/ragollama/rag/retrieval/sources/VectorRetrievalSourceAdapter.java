package com.example.ragollama.rag.retrieval.sources;

import com.example.ragollama.rag.retrieval.RetrievalProperties;
import com.example.ragollama.rag.retrieval.RetrievalSource;
import com.example.ragollama.rag.retrieval.search.VectorSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
@Order(1)
@RequiredArgsConstructor
public class VectorRetrievalSourceAdapter implements RetrievalSource {

    private final VectorSearchService vectorSearchService;
    private final RetrievalProperties properties;

    @Override
    public Mono<List<Document>> retrieve(String query, Filter.Expression filter, int limit, double threshold) {
        // Используем настройки из properties, если limit/threshold не переопределены вызывающим кодом
        int effectiveLimit = limit > 0 ? limit : properties.hybrid().vectorSearch().topK();
        double effectiveThreshold = threshold > 0 ? threshold : properties.hybrid().vectorSearch().similarityThreshold();

        return vectorSearchService.search(List.of(query), effectiveLimit, effectiveThreshold, filter, null);
    }

    @Override
    public String getName() {
        return "VectorSearch";
    }
}
