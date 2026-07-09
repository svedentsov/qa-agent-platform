package com.svedentsov.qa.orchestration.runtime.postrun;

import reactor.core.publisher.Mono;

/**
 * Задает локальный контракт Post Run Learning Reviewer для контура post-run анализа agent runtime.
 */
public interface PostRunLearningReviewer {

    Mono<PostRunReviewerOutput> review(PostRunEvidencePackage evidence);
}
