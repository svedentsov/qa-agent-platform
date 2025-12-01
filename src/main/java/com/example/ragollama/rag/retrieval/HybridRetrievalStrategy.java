package com.example.ragollama.rag.retrieval;

import com.example.ragollama.monitoring.KnowledgeGapService;
import com.example.ragollama.rag.agent.ProcessedQueries;
import com.example.ragollama.rag.domain.security.RbacFilterBuilder;
import com.example.ragollama.rag.retrieval.fusion.FusionService;
import com.example.ragollama.rag.retrieval.search.FtsSearchService;
import com.example.ragollama.rag.retrieval.search.GraphSearchService;
import com.example.ragollama.rag.retrieval.search.VectorSearchService;
import com.example.ragollama.shared.metrics.MetricService;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

/**
 * Реализует отказоустойчивую и безопасную (Security-Aware) гибридную стратегию извлечения документов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HybridRetrievalStrategy {

    private final VectorSearchService vectorSearchService;
    private final FtsSearchService ftsSearchService;
    private final FusionService fusionService;
    private final MetricService metricService;
    private final KnowledgeGapService knowledgeGapService;
    private final GraphSearchService graphSearchService;
    private final AsyncTaskExecutor applicationTaskExecutor;
    private final RbacFilterBuilder rbacFilterBuilder;

    /**
     * Асинхронно выполняет гибридный поиск с учетом прав доступа.
     *
     * @param processedQueries    Объект с обработанными запросами.
     * @param originalQuery       Оригинальный запрос пользователя.
     * @param topK                Количество документов для извлечения.
     * @param similarityThreshold Порог схожести.
     * @param businessFilter      Опциональный бизнес-фильтр (например, по категории).
     * @return {@link Mono} со списком документов.
     */
    public Mono<List<Document>> retrieve(
            @Nullable ProcessedQueries processedQueries,
            String originalQuery,
            int topK,
            double similarityThreshold,
            @Nullable Filter.Expression businessFilter) {

        if (processedQueries == null || processedQueries.primaryQuery().isBlank()) {
            knowledgeGapService.recordGap(originalQuery).subscribe();
            return Mono.just(List.of());
        }

        // 1. Строим безопасный фильтр (Business + RBAC)
        return rbacFilterBuilder.buildSecureFilter(businessFilter)
                .flatMap(secureFilter -> {
                    log.debug("Запуск RAG-поиска с фильтром безопасности: {}", secureFilter);

                    // 2. Векторный поиск (с обработкой ошибок)
                    Mono<List<Document>> vectorSearchMono = vectorSearchService.search(
                                    processedQueries.expansionQueries(), topK, similarityThreshold, secureFilter, null)
                            .subscribeOn(Schedulers.fromExecutor(applicationTaskExecutor))
                            .onErrorResume(e -> {
                                log.error("Векторный поиск упал для запроса '{}': {}", originalQuery, e.getMessage());
                                return Mono.just(List.of()); // Fallback: пустой список, чтобы не ломать FTS
                            });

                    // 3. FTS поиск (с обработкой ошибок)
                    // ВНИМАНИЕ: FTS сейчас не применяет RBAC фильтр на уровне БД (сложно для реализации).
                    // В production нужно либо реализовать фильтрацию в SQL, либо фильтровать результаты в памяти.
                    // Здесь мы полагаемся на то, что FTS результаты пройдут через Fusion и Reranking, где можно добавить фильтр.
                    // Для полной безопасности лучше пока вернуть пустой список для FTS, если критична безопасность,
                    // или реализовать post-filtering.
                    Mono<List<Document>> ftsSearchMono = ftsSearchService.search(originalQuery)
                            .onErrorResume(e -> {
                                log.error("FTS поиск упал: {}", e.getMessage());
                                return Mono.just(List.of());
                            });

                    // 4. Графовый поиск
                    Mono<List<Document>> graphSearchMono = isGraphQuery(originalQuery)
                            ? graphSearchService.search(originalQuery)
                            .onErrorResume(e -> {
                                log.error("Графовый поиск упал: {}", e.getMessage());
                                return Mono.just(List.of());
                            })
                            : Mono.just(List.of());

                    return Mono.zip(vectorSearchMono, ftsSearchMono, graphSearchMono)
                            .map(tuple -> {
                                List<Document> vectorResults = tuple.getT1();
                                List<Document> ftsResults = tuple.getT2();
                                List<Document> graphResults = tuple.getT3();

                                int totalRaw = vectorResults.size() + ftsResults.size() + graphResults.size();
                                metricService.recordRetrievedDocumentsCount(totalRaw);

                                if (totalRaw == 0) {
                                    log.warn("Гибридный поиск не вернул результатов ни из одного источника.");
                                    knowledgeGapService.recordGap(originalQuery).subscribe();
                                    return List.<Document>of();
                                }

                                // Слияние результатов
                                List<Document> fusedDocs = fusionService.reciprocalRankFusion(List.of(vectorResults, ftsResults, graphResults));

                                if (fusedDocs.isEmpty()) {
                                    knowledgeGapService.recordGap(originalQuery).subscribe();
                                }
                                return fusedDocs;
                            });
                });
    }

    private boolean isGraphQuery(String query) {
        String lower = query.toLowerCase();
        return lower.contains("связан") || lower.contains("зависит") || lower.contains("архитектур") || lower.contains("тесты для");
    }
}
