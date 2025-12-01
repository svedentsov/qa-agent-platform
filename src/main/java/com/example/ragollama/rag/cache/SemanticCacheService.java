package com.example.ragollama.rag.cache;

import com.example.ragollama.rag.domain.model.RagAnswer;
import com.example.ragollama.shared.config.properties.AppProperties;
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
    private final com.example.ragollama.shared.caching.VectorCacheService springCacheService; // Для очистки Spring Cache

    /**
     * Пытается найти ответ в кеше по семантической схожести.
     *
     * @param query Запрос пользователя.
     * @return Mono с {@link RagAnswer}, если найдено совпадение, иначе пустой Mono.
     */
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

    /**
     * Полностью очищает семантический кэш (таблицу semantic_cache) и
     * кэш уровня приложения (Caffeine/Redis).
     */
    public Mono<Void> clearAll() {
        log.info("Ручная очистка семантического кэша инициирована.");
        springCacheService.evictAll(); // Чистим @Cacheable кэши
        return repository.deleteAll(); // Чистим таблицу БД
    }
}
