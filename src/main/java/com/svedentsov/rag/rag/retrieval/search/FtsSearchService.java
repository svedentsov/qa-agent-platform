package com.svedentsov.rag.rag.retrieval.search;

import com.svedentsov.rag.rag.domain.retrieval.DocumentFtsRepository;
import com.svedentsov.rag.rag.retrieval.RetrievalProperties;
import com.svedentsov.rag.shared.aop.ResilientDatabaseOperation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class FtsSearchService {

    private final DocumentFtsRepository ftsRepository;
    private final RetrievalProperties retrievalProperties;

    public Mono<List<Document>> search(String query) {
        return searchAsync(query)
                .subscribeOn(Schedulers.boundedElastic());
    }

    @Cacheable("fts_search_results")
    @ResilientDatabaseOperation
    public Mono<List<Document>> searchAsync(String query) {
        log.info("Промах кэша FTS. Выполнение полнотекстового поиска для: '{}'", query);
        int ftsTopK = retrievalProperties.hybrid().fts().topK();
        return ftsRepository.searchByKeywords(query, ftsTopK);
    }
}
