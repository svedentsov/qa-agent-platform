package com.svedentsov.qa.orchestration.runtime.postrun;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Задает локальный контракт Post Run Review Repository для контура post-run анализа agent runtime.
 */
public interface PostRunReviewRepository extends ReactiveCrudRepository<PostRunReviewRecord, UUID> {

    Mono<PostRunReviewRecord> findFirstByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprintOrderByGenerationDescCreatedAtDesc(
            UUID trajectoryId,
            String reviewerVersion,
            String runtimeModeFingerprint
    );

    /** Compatibility alias; generations require deterministic latest-first lookup. */
    default Mono<PostRunReviewRecord> findByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprint(
            UUID trajectoryId,
            String reviewerVersion,
            String runtimeModeFingerprint
    ) {
        return findFirstByTrajectoryIdAndReviewerVersionAndRuntimeModeFingerprintOrderByGenerationDescCreatedAtDesc(
                trajectoryId,
                reviewerVersion,
                runtimeModeFingerprint
        );
    }

    Flux<PostRunReviewRecord> findAllByOrderByCreatedAtDesc();

    Flux<PostRunReviewRecord> findByStatusOrderByCreatedAtDesc(String status);

    Flux<PostRunReviewRecord> findByOutcomeOrderByCreatedAtDesc(String outcome);

    Mono<Long> countByStatus(String status);

    Mono<Long> countByOutcome(String outcome);
}
