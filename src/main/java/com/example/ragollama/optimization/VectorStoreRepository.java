package com.example.ragollama.optimization;

import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class VectorStoreRepository {

    private final DatabaseClient databaseClient;

    public Mono<Long> deleteByDocumentId(String documentId) {
        final String sql = "DELETE FROM vector_store WHERE metadata ->> 'documentId' = :documentId";
        return databaseClient.sql(sql)
                .bind("documentId", documentId)
                .fetch()
                .rowsUpdated();
    }

    public Mono<Long> deleteByDocumentIds(List<String> documentIds) {
        if (documentIds == null || documentIds.isEmpty()) {
            return Mono.just(0L);
        }
        final String sql = "DELETE FROM vector_store WHERE metadata ->> 'documentId' IN (:documentIds)";
        return databaseClient.sql(sql)
                .bind("documentIds", documentIds)
                .fetch()
                .rowsUpdated();
    }

    public Flux<String> findDocumentIdsByMetadata(String key, String value) {
        if (!key.matches("^[a-zA-Z0-9_]+$")) {
            return Flux.error(new IllegalArgumentException("Invalid metadata key: " + key));
        }

        String sql = String.format("SELECT DISTINCT metadata->>'documentId' as doc_id FROM vector_store WHERE metadata->>'%s' = :value", key);

        return databaseClient.sql(sql)
                .bind("value", value)
                .map((row, metadata) -> row.get("doc_id", String.class))
                .all();
    }
}
