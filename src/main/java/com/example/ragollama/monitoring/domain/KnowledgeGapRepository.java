package com.example.ragollama.monitoring.domain;

import com.example.ragollama.monitoring.model.KnowledgeGap;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Реактивный репозиторий для KnowledgeGap.
 * <p>
 * В эту версию добавлен метод для удаления записи по тексту запроса,
 * что необходимо для замыкания цикла обратной связи в когнитивном ядре.
 */
@Repository
public interface KnowledgeGapRepository extends ReactiveCrudRepository<KnowledgeGap, UUID> {

    /**
     * Удаляет все записи о "пробелах в знаниях", соответствующие
     * указанному тексту запроса.
     * <p>
     * Этот метод вызывается агентом {@code KnowledgeIntegrationAgent} после
     * успешной индексации новой информации, чтобы система не пыталась
     * повторно исследовать уже изученную тему.
     *
     * @param queryText Текст запроса, который был успешно обработан.
     * @return {@link Mono<Void>}, который завершается после выполнения операции удаления.
     */
    @Modifying
    @Query("DELETE FROM knowledge_gaps WHERE query_text = :queryText")
    Mono<Void> deleteByQueryText(String queryText);
}
