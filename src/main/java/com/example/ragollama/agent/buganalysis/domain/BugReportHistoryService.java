package com.example.ragollama.agent.buganalysis.domain;

import com.example.ragollama.rag.retrieval.HybridRetrievalStrategy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class BugReportHistoryService {

    private final HybridRetrievalStrategy retrievalStrategy;

    public Mono<List<Document>> fetchAllBugReports() {
        log.info("Извлечение всех баг-репортов из базы знаний для анализа паттернов...");
        Filter.Expression filter = new Filter.Expression(
                Filter.ExpressionType.EQ,
                new Filter.Key("metadata.doc_type"),
                new Filter.Value("bug_report")
        );
        return retrievalStrategy.retrieve(null, "*", 1000, 0.0, filter);
    }
}
