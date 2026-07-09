package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

import java.util.UUID;

/**
 * Задает локальный контракт Post Run Review Audit Repository для контура post-run анализа agent runtime.
 */
public interface PostRunReviewAuditRepository extends ReactiveCrudRepository<PostRunReviewAuditEvent, UUID> {

    Flux<PostRunReviewAuditEvent> findByReviewIdOrderByCreatedAtDesc(UUID reviewId);
}
