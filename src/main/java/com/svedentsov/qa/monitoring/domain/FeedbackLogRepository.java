package com.svedentsov.qa.monitoring.domain;

import com.svedentsov.qa.monitoring.model.FeedbackLog;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.util.UUID;

@Repository
public interface FeedbackLogRepository extends ReactiveCrudRepository<FeedbackLog, UUID> {
    Mono<FeedbackLog> findByRequestId(String requestId);

    Mono<FeedbackLog> findByIdAndProjectId(UUID id, UUID projectId);
}
