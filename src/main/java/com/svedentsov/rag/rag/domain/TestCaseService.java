package com.svedentsov.rag.rag.domain;

import com.svedentsov.rag.indexing.IndexingPipelineService;
import com.svedentsov.rag.indexing.IndexingRequest;
import com.svedentsov.rag.rag.agent.QueryProcessingPipeline;
import com.svedentsov.rag.rag.api.dto.ManualIndexRequest;
import com.svedentsov.rag.rag.retrieval.HybridRetrievalStrategy;
import com.svedentsov.rag.rag.retrieval.RetrievalProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

@Service
@Slf4j
@RequiredArgsConstructor
public class TestCaseService {

    private final QueryProcessingPipeline queryProcessingPipeline;
    private final HybridRetrievalStrategy retrievalStrategy;
    private final RetrievalProperties retrievalProperties;
    private final IndexingPipelineService indexingPipelineService;

    public Mono<List<Document>> findRelevantTestCases(String query) {
        log.info("Поиск релевантных тест-кейсов для запроса: '{}'", query);
        Filter.Expression filter = new Filter.Expression(
                Filter.ExpressionType.EQ,
                new Filter.Key("metadata.doc_type"),
                new Filter.Value("test_case")
        );
        var retrievalConfig = retrievalProperties.hybrid().vectorSearch();
        return queryProcessingPipeline.process(query)
                .flatMap(processedQueries -> retrievalStrategy.retrieve(
                        processedQueries,
                        query,
                        retrievalConfig.topK(),
                        retrievalConfig.similarityThreshold(),
                        filter
                ));
    }

    public void indexManualTestCase(ManualIndexRequest request) {
        log.info("Запуск ручной индексации для тест-кейса: {}", request.filePath());
        IndexingRequest indexingRequest = new IndexingRequest(
                request.filePath(),
                request.filePath(),
                request.content(),
                Map.of("doc_type", "test_case")
        );
        indexingPipelineService.process(indexingRequest);
    }
}
