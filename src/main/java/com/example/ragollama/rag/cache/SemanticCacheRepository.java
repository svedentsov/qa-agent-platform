package com.example.ragollama.rag.cache;

import com.example.ragollama.rag.domain.model.SourceCitation;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Репозиторий для работы с семантическим кешем.
 * Использует нативные SQL-запросы для векторных операций.
 */
@Slf4j
@Repository
@RequiredArgsConstructor
public class SemanticCacheRepository {

    private final DatabaseClient databaseClient;
    private final ObjectMapper objectMapper;

    /**
     * Ищет наиболее похожую запись в кеше.
     */
    public Mono<SemanticCacheEntry> findSimilar(float[] embedding, double threshold) {
        String vectorStr = Arrays.toString(embedding);
        String sql = """
                SELECT id, query_text, answer_text, source_citations, hit_count, created_at, last_accessed_at,
                       1 - (embedding <=> :vector::vector) as similarity
                FROM semantic_cache
                WHERE 1 - (embedding <=> :vector::vector) > :threshold
                ORDER BY similarity DESC
                LIMIT 1
                """;

        return databaseClient.sql(sql)
                .bind("vector", vectorStr)
                .bind("threshold", threshold)
                .map((row, metadata) -> {
                    try {
                        String citationsJson = row.get("source_citations", String.class);
                        List<SourceCitation> citations = Collections.emptyList();
                        if (citationsJson != null) {
                            citations = objectMapper.readValue(citationsJson, new TypeReference<>() {
                            });
                        }
                        return SemanticCacheEntry.builder()
                                .id(row.get("id", UUID.class))
                                .queryText(row.get("query_text", String.class))
                                .answerText(row.get("answer_text", String.class))
                                .sourceCitations(citations)
                                .hitCount(row.get("hit_count", Integer.class))
                                .createdAt(row.get("created_at", OffsetDateTime.class))
                                .lastAccessedAt(row.get("last_accessed_at", OffsetDateTime.class))
                                .build();
                    } catch (JsonProcessingException e) {
                        log.error("Ошибка десериализации source_citations из кеша", e);
                        return null;
                    }
                })
                .one();
    }

    /**
     * Сохраняет новую запись в кеш.
     */
    public Mono<Void> save(String queryText, float[] embedding, String answerText, List<SourceCitation> citations) {
        String vectorStr = Arrays.toString(embedding);
        String citationsJson;
        try {
            citationsJson = objectMapper.writeValueAsString(citations);
        } catch (JsonProcessingException e) {
            return Mono.error(e);
        }

        String sql = """
                INSERT INTO semantic_cache (query_text, embedding, answer_text, source_citations)
                VALUES (:query, :vector::vector, :answer, :citations::jsonb)
                """;

        return databaseClient.sql(sql)
                .bind("query", queryText)
                .bind("vector", vectorStr)
                .bind("answer", answerText)
                .bind("citations", Json.of(citationsJson))
                .then();
    }

    /**
     * Обновляет статистику использования записи кеша.
     */
    public Mono<Void> updateHit(UUID id) {
        String sql = "UPDATE semantic_cache SET hit_count = hit_count + 1, last_accessed_at = NOW() WHERE id = :id";
        return databaseClient.sql(sql)
                .bind("id", id)
                .then();
    }

    /**
     * Удаляет все записи из таблицы semantic_cache.
     * Используется для административного сброса кэша.
     */
    public Mono<Void> deleteAll() {
        log.warn("Полная очистка таблицы semantic_cache.");
        return databaseClient.sql("TRUNCATE TABLE semantic_cache")
                .then();
    }
}
