package com.example.ragollama.consciousness;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface AiEmotionStateRepository extends ReactiveCrudRepository<AiEmotionState, String> {
}
