package com.example.ragollama.rag.retrieval;

import com.example.ragollama.monitoring.KnowledgeGapService;
import com.example.ragollama.rag.agent.ProcessedQueries;
import com.example.ragollama.rag.domain.security.RbacFilterBuilder;
import com.example.ragollama.rag.retrieval.fusion.FusionService;
import com.example.ragollama.shared.metrics.MetricService;
import jakarta.annotation.Nullable;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Collections;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class HybridRetrievalStrategy {

    private final List<RetrievalSource> retrievalSources;
    private final FusionService fusionService;
    private final MetricService metricService;
    private final KnowledgeGapService knowledgeGapService;
    private final AsyncTaskExecutor applicationTaskExecutor;
    private final RbacFilterBuilder rbacFilterBuilder;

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

        return rbacFilterBuilder.buildSecureFilter(businessFilter)
                .flatMap(secureFilter -> executeSources(originalQuery, processedQueries.expansionQueries(), topK, similarityThreshold, secureFilter));
    }

    private Mono<List<Document>> executeSources(String originalQuery, List<String> expansionQueries, int topK, double threshold, Filter.Expression filter) {
        log.debug("Запуск гибридного поиска по {} источникам для запроса: '{}'", retrievalSources.size(), originalQuery);

        // Используем Flux.merge для параллельного запуска всех источников
        return Flux.fromIterable(retrievalSources)
                .filter(source -> source.shouldExecute(originalQuery))
                .flatMap(source -> {
                    // Для векторного поиска можно использовать расширенные запросы,
                    // но здесь для унификации передаем основной запрос.
                    // Если источник поддерживает expansionQueries, он может быть расширен.
                    return source.retrieve(originalQuery, filter, topK, threshold)
                            .subscribeOn(Schedulers.fromExecutor(applicationTaskExecutor))
                            .onErrorResume(e -> {
                                log.error("Источник '{}' вернул ошибку: {}", source.getName(), e.getMessage());
                                return Mono.just(Collections.emptyList());
                            });
                })
                .collectList()
                .map(listOfLists -> {
                    int totalRaw = listOfLists.stream().mapToInt(List::size).sum();
                    metricService.recordRetrievedDocumentsCount(totalRaw);

                    if (totalRaw == 0) {
                        log.warn("Гибридный поиск не вернул результатов ни из одного источника.");
                        knowledgeGapService.recordGap(originalQuery).subscribe();
                        return List.<Document>of();
                    }

                    List<Document> fusedDocs = fusionService.reciprocalRankFusion(listOfLists);

                    if (fusedDocs.isEmpty()) {
                        knowledgeGapService.recordGap(originalQuery).subscribe();
                    }
                    return fusedDocs;
                });
    }
}
