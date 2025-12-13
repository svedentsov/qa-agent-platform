package com.example.ragollama.optimization;

import lombok.RequiredArgsConstructor;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;

/**
 * Репозиторий для выполнения низкоуровневых операций с таблицей `vector_store`,
 * которые не покрываются стандартным интерфейсом {@link org.springframework.ai.vectorstore.VectorStore}.
 */
@Repository
@RequiredArgsConstructor
public class VectorStoreRepository {

    private final DatabaseClient databaseClient;

    /**
     * Асинхронно удаляет все чанки, принадлежащие определенному документу.
     *
     * @param documentId Уникальный идентификатор документа.
     * @return {@link Mono} с количеством удаленных строк.
     */
    public Mono<Long> deleteByDocumentId(String documentId) {
        final String sql = "DELETE FROM vector_store WHERE metadata ->> 'documentId' = :documentId";
        return databaseClient.sql(sql)
                .bind("documentId", documentId)
                .fetch()
                .rowsUpdated();
    }

    /**
     * Асинхронно удаляет все чанки для списка идентификаторов документов.
     *
     * @param documentIds Список ID документов.
     * @return {@link Mono} с количеством удаленных строк.
     */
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

    /**
     * Находит все уникальные documentId, у которых в метаданных есть указанный ключ с заданным значением.
     * Используется для получения списка всех проиндексированных страниц определенного пространства (space_key).
     *
     * @param key   Ключ метаданных (например, "space_key").
     * @param value Значение (например, "DS").
     * @return Поток уникальных documentId.
     */
    public Flux<String> findDocumentIdsByMetadata(String key, String value) {
        // Валидация ключа для предотвращения SQL-инъекций, так как он подставляется в строку запроса
        if (!key.matches("^[a-zA-Z0-9_]+$")) {
            return Flux.error(new IllegalArgumentException("Invalid metadata key: " + key));
        }

        // Используем форматирование для ключа JSON, так как R2DBC bind не всегда работает внутри оператора ->>
        String sql = String.format("SELECT DISTINCT metadata->>'documentId' as doc_id FROM vector_store WHERE metadata->>'%s' = :value", key);

        return databaseClient.sql(sql)
                .bind("value", value)
                .map((row, metadata) -> row.get("doc_id", String.class))
                .all();
    }
}
