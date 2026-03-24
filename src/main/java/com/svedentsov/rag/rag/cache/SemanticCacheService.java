package com.svedentsov.rag.rag.cache;

import com.svedentsov.rag.rag.domain.model.RagAnswer;
import com.svedentsov.rag.shared.caching.VectorCacheService;
import com.svedentsov.rag.shared.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class SemanticCacheService {

    private final SemanticCacheRepository repository;
    private final EmbeddingModel embeddingModel;
    private final AppProperties appProperties;
    private final VectorCacheService springCacheService;

    public Mono<RagAnswer> findCachedAnswer(String query) {
        if (!appProperties.rag().cache().enabled()) return Mono.empty();
        return Mono.fromCallable(() -> embeddingModel.embed(query))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(embedding ->
                        repository.findSimilar(embedding, appProperties.rag().cache().similarityThreshold())
                                .flatMap(entry -> repository.updateHit(entry.getId())
                                        .thenReturn(new RagAnswer(
                                                entry.getAnswerText(),
                                                entry.getSourceCitations(),
                                                List.of(),
                                                "Cached Response"
                                        )))
                );
    }

    public Mono<Void> cacheResponse(String query, RagAnswer answer) {
        if (!appProperties.rag().cache().enabled() || answer.answer() == null || answer.answer().isBlank()) {
            return Mono.empty();
        }
        return Mono.fromCallable(() -> embeddingModel.embed(query))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(embedding -> repository.save(query, embedding, answer.answer(), answer.sourceCitations()))
                .onErrorResume(e -> Mono.empty());
    }

    public Mono<Void> clearAll() {
        springCacheService.evictAll();
        return repository.deleteAll();
    }
}
