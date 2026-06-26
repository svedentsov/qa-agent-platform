package com.svedentsov.qa.rag.cache;

import com.svedentsov.qa.rag.domain.model.RagAnswer;
import com.svedentsov.qa.rag.domain.model.SourceCitation;
import com.svedentsov.qa.rag.fast.FastRagSourceScopeExtractor;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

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
                                .flatMap(entry -> cachedAnswer(query, entry))
                ));
    }

    public Mono<RagAnswer> findExactCachedAnswer(String query, String namespace) {
        if (!appProperties.rag().cache().enabled()) return Mono.empty();
        return repository.findByQueryText(cacheQueryText(query, namespace))
                .flatMap(entry -> cachedAnswer(query, entry));
    }

    public Mono<Void> cacheResponse(String query, RagAnswer answer) {
        return cacheResponse(query, "global", answer);
    }

    public Mono<Void> cacheResponse(String query, String namespace, RagAnswer answer) {
        if (!appProperties.rag().cache().enabled() || answer.answer() == null || answer.answer().isBlank()) {
            return Mono.empty();
        }
        if (!matchesSourceScope(query, answer)) {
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

    private Mono<RagAnswer> cachedAnswer(String query, SemanticCacheEntry entry) {
        RagAnswer answer = new RagAnswer(
                entry.getAnswerText(),
                entry.getSourceCitations(),
                List.of(),
                "Cached Response"
        );
        if (!matchesSourceScope(query, answer)) {
            return Mono.empty();
        }
        return repository.updateHit(entry.getId()).thenReturn(answer);
    }

    private boolean matchesSourceScope(String query, RagAnswer answer) {
        List<String> sourceNames = FastRagSourceScopeExtractor.sourceNames(query);
        if (sourceNames.isEmpty()) {
            return true;
        }
        if (answer == null || answer.sourceCitations() == null || answer.sourceCitations().isEmpty()) {
            return false;
        }
        Set<String> allowed = sourceNames.stream()
                .map(this::normalizeSource)
                .filter(value -> !value.isBlank())
                .collect(Collectors.toSet());
        if (allowed.isEmpty()) {
            return true;
        }
        return answer.sourceCitations().stream()
                .map(this::citationSourceName)
                .map(this::normalizeSource)
                .allMatch(allowed::contains);
    }

    private String citationSourceName(SourceCitation citation) {
        if (citation == null) {
            return "";
        }
        if (citation.sourceName() != null && !citation.sourceName().isBlank()) {
            return citation.sourceName();
        }
        Map<String, Object> metadata = citation.metadata();
        if (metadata == null) {
            return "";
        }
        Object source = metadata.get("source");
        return source == null ? "" : String.valueOf(source);
    }

    private String normalizeSource(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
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
