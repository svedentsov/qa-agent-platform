package com.example.ragollama.consciousness;

import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Реактивный репозиторий для журнала "сознания" AI.
 * <p>
 * Добавлен кастомный метод с поддержкой пагинации {@link Pageable}
 * для эффективной выборки данных.
 */
@Repository
public interface AiConsciousnessLogRepository extends ReactiveCrudRepository<AiConsciousnessLog, UUID> {

    /**
     * Находит все записи с поддержкой пагинации и сортировки.
     * Spring Data R2DBC автоматически добавит к этому запросу LIMIT/OFFSET
     * и ORDER BY на основе переданного объекта Pageable.
     *
     * @param pageable Объект с информацией о странице, размере и сортировке.
     * @return Поток {@link Flux} с записями для запрошенной страницы.
     */
    @Query("SELECT * FROM ai_consciousness_log")
    Flux<AiConsciousnessLog> findAllBy(Pageable pageable);
}
