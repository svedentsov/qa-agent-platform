package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.AiEmotionStateHistory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Реактивный репозиторий для истории изменений эмоционального состояния AI.
 * <p>
 * Работает с сущностью {@link AiEmotionStateHistory} и ее UUID-ключом.
 */
@Repository
public interface AiEmotionStateHistoryRepository extends ReactiveCrudRepository<AiEmotionStateHistory, UUID> {

    /**
     * Находит все записи с поддержкой пагинации и сортировки.
     *
     * @param pageable Объект с информацией о странице, размере и сортировке.
     * @return Поток {@link Flux} с записями для запрошенной страницы.
     */
    @Query("SELECT * FROM ai_emotion_state_history")
    Flux<AiEmotionStateHistory> findAllBy(Pageable pageable);
}
