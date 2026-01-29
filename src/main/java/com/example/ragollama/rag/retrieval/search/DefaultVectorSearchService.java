package com.example.ragollama.rag.retrieval.search;

import com.example.ragollama.shared.exception.RetrievalException;
import com.example.ragollama.shared.metrics.MetricService;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.dao.DataAccessException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * Базовая реализация {@link VectorSearchService}, адаптированная для R2DBC и реактивного стека.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DefaultVectorSearchService implements VectorSearchService {

    private final VectorStore vectorStore;
    private final MetricService metricService;
    private final DatabaseClient databaseClient;

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<List<Document>> search(List<String> queries, int topK, double similarityThreshold, @Nullable Filter.Expression filter, @Nullable Integer efSearch) {
        Mono<Void> setupMono = configureSearchParameters(efSearch);
        return setupMono.then(
                Flux.fromIterable(queries)
                        .parallel() // Включаем реактивный параллелизм
                        .runOn(Schedulers.boundedElastic()) // Выполняем на I/O-оптимизированном пуле
                        .flatMap(query -> performSingleSearchAsync(query, topK, similarityThreshold, filter))
                        .sequential() // Возвращаемся к последовательному потоку для сбора результатов
                        .flatMap(Flux::fromIterable)
                        .distinct(Document::getId) // Дедупликация по ID документа
                        .collectList()
        );
    }

    private Mono<Void> configureSearchParameters(@Nullable Integer efSearch) {
        if (efSearch != null) {
            log.debug("Установка локального параметра hnsw.ef_search = {} для текущего запроса.", efSearch);
            return databaseClient.sql("SET LOCAL hnsw.ef_search = :efSearch")
                    .bind("efSearch", efSearch)
                    .then();
        }
        return Mono.empty();
    }

    private Mono<List<Document>> performSingleSearchAsync(String query, int topK, double threshold, Filter.Expression filter) {
        return Mono.fromCallable(() -> {
            try {
                SearchRequest request = SearchRequest.builder()
                        .query(query) // Spring AI сам добавит префикс, если нужно, или передаем как есть
                        .topK(topK)
                        .similarityThreshold(threshold)
                        .filterExpression(filter)
                        .build();
                return metricService.recordTimerSync("rag.retrieval.vectors.single",
                        () -> vectorStore.similaritySearch(request));

            } catch (DataAccessException e) {
                log.error("Ошибка доступа к векторному хранилищу для запроса '{}': {}", query, e.getMessage());
                throw new RetrievalException("Не удалось выполнить поиск в векторном хранилище.", e);
            }
        });
    }
}
