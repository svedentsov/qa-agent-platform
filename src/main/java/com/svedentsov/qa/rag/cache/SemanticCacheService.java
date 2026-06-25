package com.svedentsov.qa.rag.cache;

import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.shared.caching.VectorCacheService;
import com.svedentsov.qa.shared.config.properties.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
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
        return findCachedAnswer(query, "global");
    }

    public Mono<RagAnswer> findCachedAnswer(String query, String namespace) {
        if (!appProperties.rag().cache().enabled()) return Mono.empty();
        String normalizedNamespace = normalizeNamespace(namespace);
        return findExactCachedAnswer(query, normalizedNamespace)
                .switchIfEmpty(Mono.fromCallable(() -> embeddingModel.embed(query))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(embedding ->
                        repository.findSimilar(embedding, appProperties.rag().cache().similarityThreshold(), normalizedNamespace + "\n")
                                .flatMap(entry -> repository.updateHit(entry.getId())
                                        .thenReturn(new RagAnswer(
                                                entry.getAnswerText(),
                                                entry.getSourceCitations(),
                                                List.of(),
                                                "Cached Response"
                                        )))
                ));
    }

    public Mono<RagAnswer> findExactCachedAnswer(String query, String namespace) {
        if (!appProperties.rag().cache().enabled()) return Mono.empty();
        return repository.findByQueryText(cacheQueryText(query, namespace))
                .flatMap(entry -> repository.updateHit(entry.getId())
                        .thenReturn(new RagAnswer(
                                entry.getAnswerText(),
                                entry.getSourceCitations(),
                                List.of(),
                                "Cached Response"
                        )));
    }

    public Mono<Void> cacheResponse(String query, RagAnswer answer) {
        return cacheResponse(query, "global", answer);
    }

    public Mono<Void> cacheResponse(String query, String namespace, RagAnswer answer) {
        if (!appProperties.rag().cache().enabled() || answer.answer() == null || answer.answer().isBlank()) {
            return Mono.empty();
        }
        String cacheQueryText = cacheQueryText(query, namespace);
        return Mono.fromCallable(() -> embeddingModel.embed(query))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(embedding -> repository.save(cacheQueryText, embedding, answer.answer(), answer.sourceCitations()))
                .onErrorResume(e -> Mono.empty());
    }

    public Mono<Void> clearAll() {
        springCacheService.evictAll();
        return repository.deleteAll();
    }

    private String normalizeNamespace(String namespace) {
        return namespace == null || namespace.isBlank() ? "global" : namespace.trim();
    }

    private String cacheQueryText(String query, String namespace) {
        return normalizeNamespace(namespace) + "\nhash=" + queryHash(query) + "\n" + query;
    }

    private String queryHash(String query) {
        String normalizedQuery = query == null
                ? ""
                : query.trim().replaceAll("\\s+", " ").toLowerCase();
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalizedQuery.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
