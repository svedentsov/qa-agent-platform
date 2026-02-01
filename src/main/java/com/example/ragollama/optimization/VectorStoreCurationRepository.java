package com.example.ragollama.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Repository
@RequiredArgsConstructor
public class VectorStoreCurationRepository {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    public Flux<UUID> findDocumentsForCuration(int limit) {
        final String sql = "SELECT id " +
                "FROM vector_store " +
                "WHERE metadata ->> 'kvi_score' IS NULL " +
                "LIMIT :limit";
        return databaseClient.sql(sql)
                .bind("limit", limit)
                .map((row, metadata) -> row.get("id", UUID.class))
                .all();
    }

    public Mono<String> getFullTextByDocumentId(UUID documentId) {
        final String sql = "SELECT content FROM vector_store WHERE metadata ->> 'documentId' = :docId ORDER BY id";
        return databaseClient.sql(sql)
                .bind("docId", documentId.toString())
                .map((row, metadata) -> row.get("content", String.class))
                .all()
                .collect(Collectors.joining("\n\n"));
    }

    public Mono<Long> updateMetadataByDocumentId(String documentId, Map<String, Object> fieldsToUpdate) {
        if (fieldsToUpdate.isEmpty()) {
            return Mono.just(0L);
        }
        String mergeObject;
        try {
            mergeObject = objectMapper.writeValueAsString(fieldsToUpdate);
        } catch (JsonProcessingException e) {
            return Mono.error(new IllegalArgumentException("Не удалось сериализовать поля для обновления.", e));
        }

        final String sql = "UPDATE vector_store " +
                "SET metadata = metadata || :mergeObject::jsonb " +
                "WHERE metadata ->> 'documentId' = :docId";

        return databaseClient.sql(sql)
                .bind("mergeObject", mergeObject)
                .bind("docId", documentId)
                .fetch()
                .rowsUpdated();
    }

    public Mono<Long> updateMetadataByChunkId(UUID chunkId, Map<String, Object> fieldsToUpdate) {
        if (fieldsToUpdate.isEmpty()) {
            return Mono.just(0L);
        }
        String mergeObject;
        try {
            mergeObject = objectMapper.writeValueAsString(fieldsToUpdate);
        } catch (JsonProcessingException e) {
            return Mono.error(new IllegalArgumentException("Не удалось сериализовать поля для обновления.", e));
        }

        final String sql = "UPDATE vector_store " +
                "SET metadata = metadata || :mergeObject::jsonb " +
                "WHERE id = :chunkId";

        return databaseClient.sql(sql)
                .bind("mergeObject", mergeObject)
                .bind("chunkId", chunkId)
                .fetch()
                .rowsUpdated();
    }
}
