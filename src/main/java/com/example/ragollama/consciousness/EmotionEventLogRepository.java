package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.EmotionEventLog;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Реактивный репозиторий для журнала эмоциональных событий.
 */
@Repository
public interface EmotionEventLogRepository extends ReactiveCrudRepository<EmotionEventLog, UUID> {
    /**
     * Находит последние события для анализа (например, для агента саморефлексии).
     */
    Flux<EmotionEventLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
