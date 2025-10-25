package com.example.ragollama.consciousness;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

/**
 * Реактивный репозиторий для управления состоянием AI.
 */
@Repository
public interface AiEmotionStateRepository extends ReactiveCrudRepository<AiEmotionState, String> {
}
