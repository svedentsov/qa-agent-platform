package com.example.ragollama.rag.retrieval.sources;

import com.example.ragollama.rag.retrieval.RetrievalProperties;
import com.example.ragollama.rag.retrieval.RetrievalSource;
import com.example.ragollama.rag.retrieval.search.FtsSearchService;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;

@Component
@Order(2)
@RequiredArgsConstructor
public class FtsRetrievalSourceAdapter implements RetrievalSource {

    private final FtsSearchService ftsSearchService;
    private final RetrievalProperties properties;

    @Override
    public Mono<List<Document>> retrieve(String query, Filter.Expression filter, int limit, double threshold) {
        return ftsSearchService.searchAsync(query);
    }

    @Override
    public String getName() {
        return "FullTextSearch";
    }
}
