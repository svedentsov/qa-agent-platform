package com.example.ragollama.rag.retrieval.sources;

import com.example.ragollama.rag.retrieval.RetrievalSource;
import com.example.ragollama.rag.retrieval.search.GraphSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
@Order(3)
@RequiredArgsConstructor
public class GraphRetrievalSourceAdapter implements RetrievalSource {

    private final GraphSearchService graphSearchService;

    @Override
    public Mono<List<Document>> retrieve(String query, Filter.Expression filter, int limit, double threshold) {
        return graphSearchService.search(query);
    }

    @Override
    public boolean shouldExecute(String query) {
        String lower = query.toLowerCase();
        return lower.contains("связан") ||
                lower.contains("зависит") ||
                lower.contains("архитектур") ||
                lower.contains("тесты для");
    }

    @Override
    public String getName() {
        return "GraphSearch";
    }
}
