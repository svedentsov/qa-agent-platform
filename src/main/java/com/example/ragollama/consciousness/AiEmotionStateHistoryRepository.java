package com.example.ragollama.consciousness;

import com.example.ragollama.consciousness.model.AiEmotionStateHistory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface AiEmotionStateHistoryRepository extends ReactiveCrudRepository<AiEmotionStateHistory, UUID> {
    @Query("SELECT * FROM ai_emotion_state_history")
    Flux<AiEmotionStateHistory> findAllBy(Pageable pageable);
}
