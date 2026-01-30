package com.example.ragollama.agent.analytics.domain;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class DefectRepository {

    private final VectorStore vectorStore;

    public List<Document> findRecentDefects(int days) {
        OffsetDateTime since = OffsetDateTime.now().minusDays(days);
        Filter.Expression filter = new Filter.Expression(
                Filter.ExpressionType.EQ,
                new Filter.Key("metadata.doc_type"),
                new Filter.Value("bug_report")
        );
        SearchRequest request = SearchRequest.builder()
                .query("*")
                .filterExpression(filter)
                .topK(1000)
                .build();
        return vectorStore.similaritySearch(request);
    }
}
