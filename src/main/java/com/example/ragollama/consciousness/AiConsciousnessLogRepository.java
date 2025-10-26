package com.example.ragollama.consciousness;

import org.springframework.data.domain.Pageable;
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
     * Находит все записи, отсортированные по дате создания в убывающем порядке,
     * с применением пагинации. Это стандартный и идиоматичный способ для Spring Data.
     *
     * @param pageable Объект с информацией о странице и размере.
     * @return Поток {@link Flux} с записями для запрошенной страницы.
     */
    Flux<AiConsciousnessLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
