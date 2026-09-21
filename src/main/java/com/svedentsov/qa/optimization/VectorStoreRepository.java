package com.svedentsov.qa.optimization;

import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;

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

    /**
     * Проверяет точный RAG chunkId и его подтвержденную принадлежность проекту.
     */
    public Mono<Boolean> existsByChunkIdAndProjectId(String chunkId, UUID projectId) {
        if (chunkId == null || chunkId.isBlank() || projectId == null) {
            return Mono.just(false);
        }

        return databaseClient.sql("""
                SELECT (
                    EXISTS (
                        SELECT 1
                          FROM vector_store vector_document
                         WHERE COALESCE(
                                   vector_document.metadata ->> 'chunkId',
                                   vector_document.metadata ->> 'chunk_id'
                               ) = :chunkId
                           AND (
                               EXISTS (
                                   SELECT 1
                                     FROM agent_sources source
                                    WHERE source.source_id::text = vector_document.metadata ->> 'source_id'
                                      AND source.project_id::text = :projectId
                                      AND source.deleted_at IS NULL
                               )
                               OR EXISTS (
                                   SELECT 1
                                     FROM file_metadata file
                                    WHERE file.id::text = COALESCE(
                                              vector_document.metadata ->> 'source_file_id',
                                              vector_document.metadata ->> 'file_id',
                                              vector_document.metadata ->> 'fileId'
                                          )
                                      AND file.project_id::text = :projectId
                               )
                               OR EXISTS (
                                   SELECT 1
                                     FROM knowledge_pages page
                                     JOIN test_case_sources source
                                       ON source.knowledge_page_id = page.id::text
                                    WHERE page.id::text = COALESCE(
                                              vector_document.metadata ->> 'page_id',
                                              vector_document.metadata ->> 'pageId'
                                          )
                                      AND source.project_id::text = :projectId
                               )
                               OR EXISTS (
                                   SELECT 1
                                     FROM knowledge_pages page
                                     JOIN file_metadata file
                                       ON file.id = page.source_file_id
                                    WHERE page.id::text = COALESCE(
                                              vector_document.metadata ->> 'page_id',
                                              vector_document.metadata ->> 'pageId'
                                          )
                                      AND file.project_id::text = :projectId
                               )
                           )
                    )
                ) AS document_owned
                """)
                .bind("chunkId", chunkId)
                .bind("projectId", projectId.toString())
                .map((row, metadata) -> Boolean.TRUE.equals(row.get("document_owned", Boolean.class)))
                .one();
    }
}
