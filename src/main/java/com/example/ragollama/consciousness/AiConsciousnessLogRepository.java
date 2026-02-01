package com.example.ragollama.consciousness;

import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Repository
public interface AiConsciousnessLogRepository extends ReactiveCrudRepository<AiConsciousnessLog, UUID> {
    Flux<AiConsciousnessLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
