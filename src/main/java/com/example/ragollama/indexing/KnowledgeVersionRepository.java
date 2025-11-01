package com.example.ragollama.indexing;

import com.example.ragollama.indexing.model.KnowledgeSourceVersion;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

/**
 * Реактивный репозиторий для управления сущностями {@link KnowledgeSourceVersion}.
 * <p>
 * Предоставляет базовые CRUD-операции для таблицы, хранящей историю версий
 * проиндексированных документов.
 */
@Repository
public interface KnowledgeVersionRepository extends ReactiveCrudRepository<KnowledgeSourceVersion, Integer> {
}
