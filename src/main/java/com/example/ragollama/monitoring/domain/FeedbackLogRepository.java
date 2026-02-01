package com.example.ragollama.monitoring.domain;

import com.example.ragollama.monitoring.model.FeedbackLog;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface FeedbackLogRepository extends ReactiveCrudRepository<FeedbackLog, UUID> {
    Mono<FeedbackLog> findByRequestId(String requestId);
}
